package org.visadahyu.datapavan.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.blocking.ScanMemory
import org.visadahyu.datapavan.network.blocking.ScanResults
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.proxy.LoggedApps
import org.visadahyu.datapavan.network.ui.BlockingPart
import org.visadahyu.datapavan.network.ui.BlockingSettingsView
import org.visadahyu.datapavan.network.ui.LogSwitch
import org.visadahyu.datapavan.network.ui.ProfileWords
import org.visadahyu.datapavan.network.ui.blockingParts

/**
 * W9, part 3: ADR 0047's profile reaches the one-app and one-tool choice, the log switch, tracker blocking's grades and
 * "Now"'s screen-on gate.
 */
class ProfileReachTest {
    /** The screen-off's clear (decision 1): the session's choices first, then the hand-over, then the engine's clear, then the raise. */
    @Test
    fun theScreenOffClearsTheChoiceThenHandsItThenClearsTheEngineThenRaises() {
        val steps = mutableListOf<String>()
        var pending: (() -> Unit)? = null
        fun run(off: Boolean) = NetworkProcess.clearSequence(
            off,
            clearSession = { steps += "session" },
            handOver = { after ->
                steps += "hand"
                pending = after
            },
            endPause = { steps += "end the pause" },
            clear = { steps += "clear" },
            raise = { steps += "raise" },
        )
        run(off = true)
        // Nothing is cleared or raised until the hand-over has run on the main thread.
        assertEquals(listOf("session", "hand"), steps)
        pending?.invoke()
        // A pause of "Only Oblivious DoH" would tell whoever takes the phone then what was tapped before.
        assertEquals(listOf("session", "hand", "end the pause", "clear", "raise"), steps)
        steps.clear()
        run(off = false)
        pending?.invoke()
        assertEquals(listOf("hand", "clear", "raise"), steps)
    }

    /**
     * A screen-off missed by a cached `:network` (W9 parts 3 and 3b's review, E1: Android 14's delivery group keeps only
     * the newest of the two broadcasts): the screen-on that comes with no screen-off before it does the screen-off's work
     * (the lock, and under the profile the session's choices), and an ordinary screen-on does not.
     */
    @Test
    fun aScreenOnWithNoScreenOffBeforeItDoesTheScreenOffsWork() {
        // The screen known on, then a screen-on: the screen-off between was missed.
        assertTrue(NetworkProcess.offMissed(on = true, wasOn = true))
        // The screen known off, then a screen-on: nothing was missed.
        assertFalse(NetworkProcess.offMissed(on = true, wasOn = false))
        // A screen-off is never one missed: it does its own work.
        assertFalse(NetworkProcess.offMissed(on = false, wasOn = true))
        assertFalse(NetworkProcess.offMissed(on = false, wasOn = false))
        // Along the broadcasts a process receives from a start with the screen on: only the screen-on of an off and on
        // pair (its screen-off cancelled while the process was cached), then an off and an on both delivered.
        var wasOn = true
        val cleared = listOf(true, false, true).map { on ->
            val off = NetworkProcess.offMissed(on, wasOn) || !on
            wasOn = on
            off
        }
        assertEquals(listOf(true, true, false), cleared)
    }

    /**
     * The sensor log goes with the engine's live view at every clear (ADR 0060, decision 5): the engine's is called from one
     * place of the sources, which clears the log too, and which both the screen's clear and the wipe go through.
     */
    @Test
    fun everyClearOfTheLiveViewClearsTheSensorLog() {
        val calls = File("src/main/java").walk().filter { it.extension == "kt" }
            .flatMap { file -> Regex("Engine\\.nativeClearActivity\\(\\)").findAll(file.readText()).map { file.name } }.toList()
        assertEquals(listOf("NetworkProcess.kt"), calls)
        val source = File("src/main/java/org/visadahyu/datapavan/network/NetworkProcess.kt").readText()
        val body = source.substringAfter("fun forgetLive(context: Context, goesOn: Boolean) {").substringBefore("\n    }")
        assertTrue(body, "Engine.nativeClearActivity()" in body && "SensorWatch.current?.clear()" in body && "DayMarks.current.forget()" in body && "PastDays.current.forget()" in body && "BaselineStore.of(context).clear()" in body)
        assertTrue("the screen's clear", "forgetLive(context, goesOn = on)" in source.substringAfter("private fun clearScreen(").substringAfter("clear = {").substringBefore("raise ="))
        assertTrue("a wipe's", "forgetLive(context, goesOn = false)" in source.substringAfter("fun wipeIfPending"))
        val apply = source.substringAfter("fun apply(").substringBefore("\n    }\n")
        assertTrue("and the switch, either way", "\n        SensorWatch.current?.follow(on)\n" in apply && "\n        DayMarks.current.forget()\n" in apply)
    }

    /**
     * What was read of the log's earlier days (ADR 0061, decision 4; the build's audit of 2026-12-27, M6) goes from memory at each
     * screen-off, whatever is chosen, one missed included; at each wipe and each choice of a retention, which the profile turned on
     * is; and "Now" drops what it shows of them with it, over midnight too.
     */
    @Test
    fun whatWasReadOfEarlierDaysGoesWithTheScreenAndTheLog() {
        fun source(name: String) = File("src/main/java/org/visadahyu/datapavan/network/$name").readText()
        val process = source("NetworkProcess.kt")
        val receive = process.substringAfter("private class ScreenWatch").substringAfter("override fun onReceive(").substringBefore("\n        }\n")
        assertTrue(receive, "val off = offMissed(on, screenFlow.value.on) || !on" in receive && "\n            if (off) PastDays.current.forget()\n" in receive)
        val log = source("log/ConnectionLog.kt")
        assertTrue("the process's log", "{ forgetDays(app) })" in log.substringAfter("fun of(context: Context): ConnectionLog"))
        assertTrue("PastDays.current.forget()" in log.substringAfter("private fun forgetDays(").substringBefore("\n        }\n"))
        assertTrue("a choice", "forgetRead()" in log.substringAfter("var retentionDays: Int").substringBefore("worker.execute("))
        assertTrue("a wipe", "forgetRead()" in log.substringAfter("private fun wipeNow(): Boolean {").substringBefore("context.deleteDatabase"))
        assertTrue("the profile, turned on", "log.retentionDays = 0" in process.substringAfter("internal fun logFollows("))
        val now = source("NowActivity.kt")
        assertTrue("PastDays.current.clears.drop(1).collect { dropPast() }" in now)
        for (drop in listOf("dropCopy", "dropPast")) {
            val body = now.substringAfter("private fun $drop() {").substringBefore("\n    }\n")
            assertTrue(drop, "past = null" in body && "dropMarks()" in body)
        }
        // A reading that comes back after either finds its days gone.
        assertEquals("the marks, the history's days and the week", 3, Regex("if \\(PastDays\\.current\\.clears\\.value != clears \\|\\| ").findAll(now).count())
        // The page of the last seven days (ADR 0069) keeps that it is open, and nothing that it showed.
        val marks = now.substringAfter("private fun dropMarks() {").substringBefore("\n    }\n")
        assertTrue(marks, "weekRead?.cancel()" in marks && "if (week.value != null) week.value = WeekView.Reading" in marks)
        assertTrue("PastDays.current.forget()" in now.substringAfter("private fun turnDay() {").substringBefore("\n    }\n"))
        assertTrue("PastDays.current.forget()" in now.substringAfter("override fun onDestroy() {").substringBefore("\n    }\n"))
    }

    /**
     * The opt-in baseline (ADR 0046, decision 4; ADR 0047, decision 3): the profile turned on deletes it and its key, before anything else
     * of the switch can fail, and turned off brings nothing back; a wipe takes it with the log, and so does "Delete the log now"; what waits is
     * written as the screen goes off and as the tunnel stops, after the engine's last batch.
     */
    @Test
    fun theProfileAndEveryWipeTakeTheBaseline() {
        fun source(name: String) = File("src/main/java/org/visadahyu/datapavan/network/$name").readText()
        fun inOrder(body: String, vararg parts: String) = parts.map { body.indexOf(it) }.let { at -> assertTrue("$at", at.all { it >= 0 } && at == at.sorted()) }
        val process = source("NetworkProcess.kt")
        inOrder(process.substringAfter("fun apply(").substringBefore("\n    }\n"), "DayMarks.current.forget()", "BaselineStore.of(context).let { if (on) it.wipe() else it.settle() }", "TunnelStore.of(context).setProfile(on)")
        inOrder(process.substringAfter("fun wipeIfPending(").substringBefore("\n    }\n"), "wipeLog(ConnectionLog.of(context))", "BaselineStore.of(context).wipe()", "Wipe.done(context, Stores.WIPE_NETWORK)")
        assertTrue("if (off) BaselineStore.of(context).screenOff()" in process.substringAfter("private class ScreenWatch"))
        inOrder(source("MainActivity.kt").substringAfter("onDelete = {"), "log.wipe {", "days.startAgain {", "onBaseline = {")
        val service = source("NetworkVpnService.kt")
        inOrder(service.substringAfter("private fun close() {").substringBefore("\n    }\n"), "Engine.nativeStop()", "BaselineStore.of(this).settle()")
        inOrder(service.substringAfter("fun logRecords(batch: ByteArray) {").substringBefore("\n    }\n"), "ConnectionLog.of(this).write(batch)", "BaselineStore.of(this).take(batch)")
        assertTrue("an app removed", "if (intent.action == Intent.ACTION_PACKAGE_REMOVED) org.visadahyu.datapavan.network.activity.BaselineStore" in service)
        // Of a key that works only on an unlocked phone, and in a file and under an alias of its own.
        assertTrue("KeystoreWrap(Stores.BASELINE_KEY.name, unlockedOnly = true)" in source("activity/BaselineStore.kt"))
    }

    /**
     * The days on which the opt-in notice spoke of marks (ADR 0046, decision 4) go with the yes to it, the profile and every wipe, and with what
     * the days were told by: the baseline, or the log where no baseline is kept. What waits to be looked at goes with the live view.
     */
    @Test
    fun theNoticesDaysGoWithEverythingTheyAreOf() {
        fun source(name: String) = File("src/main/java/org/visadahyu/datapavan/network/$name").readText()
        val process = source("NetworkProcess.kt")
        assertTrue("NoticeMarks.of(context).let { if (on) it.forget() else it.expire() }" in process.substringAfter("fun apply(").substringBefore("\n    }\n"))
        assertTrue("NoticeMarks.of(context).forget()" in process.substringAfter("fun wipeIfPending(").substringBefore("Wipe.done(context, Stores.WIPE_NETWORK)"))
        assertTrue("NoticeMarks.of(context).clear()" in process.substringAfter("fun forgetLive(").substringBefore("\n    }\n"))
        assertTrue("if (!BaselineStore.of(context).on) NoticeMarks.of(context).forget()" in source("log/ConnectionLog.kt").substringAfter("private fun forgetDays(").substringBefore("\n        }\n"))
        assertTrue("NoticeMarks.of(context).forget()" in source("activity/BaselineStore.kt").substringAfter("override fun forgetShown() {").substringBefore("\n        }\n"))
        assertTrue("if (!yes) marks.forget()" in source("setup/SetupActivity.kt").substringAfter("onMarks = { on ->").substringBefore("readFacts()"))
        // The yes is taken only where the phone keeps what it needs; and the days grow old by the job that the log has, with no VPN (the review's minor 8 and major 4).
        assertTrue("if (on) marks.keeps { kept -> runOnUiThread { take(kept) } } else take(false)" in source("setup/SetupActivity.kt"))
        assertTrue("NoticeMarks.of(this).expire { ConnectionLog.of(this).expireAndWrite { jobFinished(params, false) } }" in source("log/LogExpiryJob.kt"))
        assertTrue("KeystoreWrap(Stores.NOTICE_DAYS_KEY.name, unlockedOnly = true)" in source("summary/NoticeMarks.kt"))
    }

    /**
     * What an app sent by kind, and that it kept sending, are the engine's live memory and nothing else (ADR 0061, decision 6): "Now"
     * and an app's page drop their copies at each screen-off and screen-on, and take none that was read across one, which can be of
     * before the clear.
     */
    @Test
    fun theSplitAndWhatKeptSendingGoWithTheScreen() {
        val now = File("src/main/java/org/visadahyu/datapavan/network/NowActivity.kt").readText()
        fun body(function: String) = now.substringAfter(" fun $function").substringBefore("\n    }\n")
        assertTrue("if (screen.ons > 0 || !screen.on) dropCopy()" in now.substringAfter("NetworkProcess.screen.collect"))
        assertTrue(body("dropCopy()"), listOf("snapshot.value = null", "splits.value = emptyMap()", "sending = null").all { it in body("dropCopy()") })
        for ((reading, taken) in listOf("refresh()" to "snapshot.value = read.snapshot", "refreshSending()" to "copy(sending = ")) {
            val at = listOf("val screen = NetworkProcess.screen.value", "Engine.nativeActivity()", "if (cleared(screen)) return", taken).map { body(reading).indexOf(it) }
            assertTrue("$reading $at", at.all { it >= 0 } && at == at.sorted())
        }
        assertTrue(body("cleared("), "it.on != before.on || it.ons != before.ons" in now.substringAfter("private fun cleared(").substringBefore("\n\n"))
        // Read only once this screen-on's clear has run (review N6).
        assertTrue("if (open && history.value?.let { !paused.value || it.sending == null } == true) refreshSending()" in now)
    }

    /**
     * What shows of the sensors outside the app, at the switch and at a wipe (ADR 0060, decision 3): the profile, turned on, takes both yeses first and then
     * the notice with its channel; and a whole wipe, whose sweep takes the yeses, the channel too, whose name stood in Android's settings.
     */
    @Test
    fun theProfileAndAWipeTakeTheNoticeOfTheSensorsAway() {
        val source = File("src/main/java/org/visadahyu/datapavan/network/NetworkProcess.kt").readText()
        fun inOrder(body: String, vararg parts: String) = parts.map { body.indexOf(it) }.let { at -> assertTrue("$at", at.all { it >= 0 } && at == at.sorted()) }
        inOrder(source.substringAfter("fun apply(").substringBefore("\n    }\n"), "if (on) {", "SetupProgress::underProfile", "SensorWatch.current?.follow(on)", "EventsNotice.follow(context)")
        inOrder(source.substringAfter("fun wipeIfPending(").substringBefore("\n    }\n"), "Wipe.sweepDue(context)?.let {", "Wipe.sweep(context, it)", "EventsNotice.follow(context)", "AppLock.refresh(context)")
        val follow = File("src/main/java/org/visadahyu/datapavan/network/summary/EventsNotice.kt").readText().substringAfter("fun follow(").substringBefore("\n        }\n")
        inOrder(follow, "if (wanted(context)) {", "createNotificationChannel", "} else {", "cancel(context)", "deleteNotificationChannel(CHANNEL)")
    }

    /**
     * The connection log asks the running tunnel's sensor log and the days' marks for their rows, and at the stop has what is left:
     * after the last reading of the usage events, which names the last recordings' apps and tells the last of the hours, and before
     * the engine's own last records.
     */
    @Test
    fun theConnectionLogAsksTheSensorLogWhileTheTunnelRuns() {
        val source = File("src/main/java/org/visadahyu/datapavan/network/NetworkVpnService.kt").readText()
        fun inOrder(body: String, vararg parts: String) {
            val at = parts.map { body.indexOf(it) }
            assertTrue("$at", at.all { it >= 0 } && at == at.sorted())
        }
        inOrder(source.substringAfter("private fun start(intent"), "DayMarks.current.begin()", "it.start(states)", "HeldTogether(listOf(watch.rows, DayMarks.current)).also { ConnectionLog.of(this).beside = it }", "states.start()")
        inOrder(
            source.substringAfter("private fun close() {").substringBefore("\n    }\n"),
            "tracker?.stop()", "it.stop()", "DayMarks.current.took(LeftOut.of(this).apps, ::uidOfApp)", "besideLog?.let(ConnectionLog.of(this)::last)", "Engine.nativeStop()",
        )
    }

    /** "Now" shows the engine's view only with the screen on and this screen-on's clear done (review N6). */
    @Test
    fun nowWaitsForTheClearOfThisScreenOn() {
        assertTrue(NetworkProcess.Screen(on = true, ons = 2, cleared = 2).clearedNow)
        assertFalse(NetworkProcess.Screen(on = true, ons = 3, cleared = 2).clearedNow)
        assertFalse(NetworkProcess.Screen(on = false, ons = 2, cleared = 2).clearedNow)
    }

    /** The switch's effective value: off under the profile or a wipe's frozen copy, the stored value untouched (critical 1). */
    @Test
    fun theLogSwitchIsOffUnderTheProfileWhateverIsStored() {
        val disk = MemoryPreferences(mapOf("log_destinations" to true))
        assertTrue(ChainSettings.over(disk) { false }.logDestinationsInEffect)
        val profile = ChainSettings.over(disk) { true }
        assertFalse(profile.logDestinationsInEffect)
        assertTrue("the stored value stays", profile.logDestinations)
        assertFalse(ChainSettings.over(MemoryPreferences(emptyMap<String, Any>())) { false }.logDestinationsInEffect)
    }

    /** The switch's own row restarts from the counters at each clear, which sets them back (decision 2). */
    @Test
    fun theSwitchsRowRestartsFromTheCountersAtEachClear() {
        val none = LongArray(86)
        val seen = LongArray(86).also { it[LogSwitch.INFERRED] = 1 }
        assertTrue(LogSwitch.seen(before = true, running = true, sameSession = true) { none })
        assertFalse(LogSwitch.seen(before = true, running = true, sameSession = false) { none })
        assertTrue(LogSwitch.seen(before = false, running = true, sameSession = false) { seen })
    }

    /** Every string of the choice that says "log" has its `_profile` form, picked only while the switch holds. */
    @Test
    fun eachProfileFormIsPickedByTheSwitch() {
        val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
        val strings = File("src/main/res/values/strings.xml").readText()
        for ((plain, profile) in ProfileWords.FORMS) {
            assertEquals(names[plain] + "_profile", names[profile])
            assertTrue(names[profile], strings.contains("name=\"${names[profile]}\""))
            assertEquals(profile, ProfileWords.pick(plain, profile = true))
            assertEquals(plain, ProfileWords.pick(plain, profile = false))
        }
        // A string with no form is itself either way.
        assertEquals(R.string.log_switch, ProfileWords.pick(R.string.log_switch, profile = true))
        // Every `_profile` string of the choice is in the table, but the switch's note and the count's, which the note
        // picks, and the lock's, onboarding's and the list's own, which are no choice's; and guide_note_remote_profile, a
        // tool guide's note on a tool's remote profile, whose name only ends the same way (translated earlier, so this
        // test saw it once every string lived in strings.xml). Nor are 0.3.0's four in it, each a line of its own that stands
        // under the profile: the set-up's on the sensors and on its notice, the sensors' pages', and "Only Oblivious DoH"'s; nor the one on the list by
        // which a new app is known (ADR 0070), which the setting's own section picks.
        val declared = Regex("name=\"([a-z_]+)_profile\"").findAll(strings).map { it.groupValues[1] }.toSet()
        val mapped = ProfileWords.FORMS.keys.mapNotNull(names::get).toSet()
        assertEquals(
            setOf("log_switch_note", "log_switch_note_chosen", "lock_forgot_body", "setup_summary", "chosen_list", "guide_note_remote",
                "setup_sensors", "setup_events", "sensor", "dns_only_odoh_pause", "new_apps_keeps"),
            declared - mapped,
        )
    }

    /** The list's rows: the apps then the tools, each by label, and the package's name where no label is given. */
    @Test
    fun theChosenListShowsTheAppsThenTheToolsByLabel() {
        val apps = setOf(LoggedApps.Entry("com.example.b", 1), LoggedApps.Entry("com.example.a", 2))
        val tools = setOf(LoggedApps.Entry("org.example.tool", 3))
        val labels = mapOf("com.example.a" to "Zebra", "com.example.b" to "Apple")
        val rows = org.visadahyu.datapavan.network.ChosenList.rows(apps, tools) { labels[it] }
        assertEquals(
            listOf(
                ChosenList.Row("com.example.b", "Apple", LoggedApps.Kind.APP),
                ChosenList.Row("com.example.a", "Zebra", LoggedApps.Kind.APP),
                ChosenList.Row("org.example.tool", "org.example.tool", LoggedApps.Kind.TOOL),
            ),
            rows,
        )
    }

    /**
     * The scan's copy in the network process (decision 3, minor 1): only packages installed now at the version scanned,
     * an entry gone when its package is removed or updated, merged per package, never replaced by a partial or an empty
     * read, and wiped.
     */
    @Test
    fun theScanCopyKeepsInstalledAppsAndIsNeverEmptiedByAPartialRead() {
        val a = ScanResults.Scan(lastUpdate = 1, unreadable = false, embedded = setOf(1))
        val b = ScanResults.Scan(lastUpdate = 2, unreadable = false, embedded = setOf(2))
        val installed = mapOf("a" to 1L, "b" to 2L)
        val first = ScanMemory.merged(emptyMap(), mapOf("a" to a, "b" to b, "gone" to a), installed)
        assertEquals(mapOf("a" to a, "b" to b), first)
        assertEquals("an empty read keeps the copy", first, ScanMemory.merged(first, emptyMap(), installed))
        val newer = a.copy(embedded = setOf(9))
        assertEquals(mapOf("a" to newer, "b" to b), ScanMemory.merged(first, mapOf("a" to newer), installed))
        assertEquals("removed", mapOf("b" to b), ScanMemory.merged(first, emptyMap(), mapOf("b" to 2L)))
        assertEquals("updated since", mapOf("b" to b), ScanMemory.merged(first, emptyMap(), mapOf("a" to 5L, "b" to 2L)))
        ScanMemory.merge(mapOf("a" to a), installed)
        assertTrue(ScanMemory.has())
        ScanMemory.wipe()
        assertFalse(ScanMemory.has())
        assertEquals(emptyMap<String, ScanResults.Scan>(), ScanMemory.current(installed))
    }

    /** While blocking is on and the grades wait under the profile, the section says so; never while it is off. */
    @Test
    fun theGradesLineShowsWhileTheyWait() {
        assertTrue(BlockingPart.GRADES_WAIT in blockingParts(BlockingSettingsView(on = true, gradesWait = true)))
        assertFalse(BlockingPart.GRADES_WAIT in blockingParts(BlockingSettingsView(on = true)))
        assertFalse(BlockingPart.GRADES_WAIT in blockingParts(BlockingSettingsView(on = false, gradesWait = true)))
    }
}
