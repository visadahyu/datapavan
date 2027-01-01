package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.safety.Stores
import java.io.File

/**
 * Who may call what in the check from a second phone, since the types alone do not say it: the check takes a bare question and reads a
 * stranger's bytes, so it is made in the isolated process alone, and the app reaches it only through an [Asked], which holds the 30
 * minutes and the one answer. Every place in the sources that names one of these is listed here.
 */
class SecondPhoneSourcesTest {
    /** The product's own sources of the module and of the shared one, without comments. */
    private val sources = listOf("src/main", "../shared/src/main").flatMap { root -> File(root).walkTopDown().filter { it.extension == "kt" }.toList() }
        .associate { file -> file.name to file.readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") }.joinToString("\n") { it.substringBefore("//") } }

    private fun naming(what: String) = sources.filterValues { Regex(what).containsMatchIn(it) }.keys.sorted()

    @Test
    fun theCheckIsMadeInTheIsolatedProcessAlone() {
        assertTrue(sources.size > 100)
        assertEquals(listOf("AnswerCheck.kt", "SecondPhoneService.kt"), naming("""\bAnswerCheck\("""))
        assertEquals(listOf("SecondPhoneService.kt"), naming("""NativeCore\W+readAnswer"""))
        assertEquals(listOf("SecondPhoneLink.kt"), naming("""\bSecondPhoneService::class"""))
        assertEquals(listOf("SecondPhoneService.kt"), naming("""\bAnswerCodes\.Gathering\(\)"""))
        // The unpacking too, which AnswerCheck does by its default.
        assertEquals(listOf("AnswerCheck.kt"), naming("""AnswerPacking\W+unpack\b"""))
    }

    @Test
    fun theAppReachesItThroughAnAskedQuestion() {
        assertEquals(listOf("AnswerReading.kt", "SecondPhoneLink.kt"), naming("""\bSecondPhoneLink\("""))
        assertEquals(listOf("AnswerReading.kt"), naming("""\basked\.take\b"""))
        // Its processes and lists are Android's: only a test gives it others.
        assertEquals(1, Regex("""\bconstructor\(context: Context, asked: Asked, memory: RememberedPhones = RememberedPhones\(context\)\) : this\(""").findAll(sources.getValue("AnswerReading.kt")).count())
        // Made with the one clock that its own function gives.
        assertEquals(listOf("Asked.kt"), naming("""\bAsked\((Question|question)"""))
        assertEquals(1, Regex("""SystemClock::elapsedRealtime""").findAll(sources.getValue("Asked.kt")).count())
    }

    /**
     * Nothing of a check is remembered, on either phone, without its user's yes (ADR 0071, decisions 5 and 7). The types ask for one; that only a button gives it stands here: one on each
     * phone, in the tap itself, so that none is made before it or kept for later. The debug builds' commands stand for such taps.
     */
    @Test
    fun aYesIsGivenByNobodyButAButton() {
        assertEquals("one page on each phone has the button", listOf("SecondPhoneMemory.kt", "SecondPhoneScreens.kt"), naming("""\bYes\.given\b"""))
        val (remembers, recognises) = listOf("SecondPhoneMemory.kt", "SecondPhoneScreens.kt").map(sources::getValue)
        for (page in listOf(remembers, recognises)) assertEquals("and one alone", 1, Regex("""\bYes\.given\b""").findAll(page).count())
        stands("on the phone that is checked", "Main(R.string.second_choice_yes, \"second-recognise\") { flow.recognise(Yes.given()) }\n", recognises)
        stands(
            "on the one that checks",
            "Other(if (told is Told.First) R.string.second_remember else R.string.second_remember_now, \"second-remember\", enabled = now.work == null) { flow.remember(Yes.given(), name.value) }\n", remembers,
        )
        // What forgets and names is in a tap too, and what is forgotten is asked about first.
        for (call in listOf("flow.forget(pair)", "flow.forget() }", "flow.rename(")) assertEquals(call, 1, Regex(Regex.escape(call)).findAll(remembers).count())
        // By the yes of that question and not by its no: each as it is written, and the two buttons of the one dialog.
        fun question(shown: String, title: String, body: String, closes: String, forgets: String) = "    $shown ForgetDialog(R.string.second_forget_$title, R.string.second_forget_$body, { $closes; $forgets }) { $closes }"
        assertEquals(
            listOf(
                question("one?.let { pair ->", "one_title", "here", "one = null", "flow.forget(pair)") + " }", question("if (all)", "all_title", "here", "all = false", "flow.forgetAll()"),
                question("if (all)", "all_title", "there", "all = false", "flow.forgetAll()"), question("if (asks)", "one_title", "there", "asks = false", "flow.forget()"),
                question("if (all)", "all_title", "there", "all = false", "flow.forgetAll()"),
            ),
            remembers.lines().filter { "flow.forget" in it },
        )
        stands("its yes", "    confirmButton = { TextButton(onClick = onYes, modifier = Modifier.testTag(\"second-forget-yes\")) { Text(stringResource(R.string.second_forget)) } },\n", remembers)
        stands("its no", "    dismissButton = { TextButton(onClick = onNo, modifier = Modifier.testTag(\"second-forget-no\")) { Text(stringResource(SharedR.string.profile_cancel)) } },\n", remembers)
        stands("and any other way out of it", "    onDismissRequest = onNo,\n", remembers)
        assertEquals(emptyList<String>(), naming("""\bfirst\(\w+, yes\b|\bremember\(\w+, yes\b""").filter { it !in setOf("Recognisers.kt", "RememberedPhones.kt", "CheckingFlow.kt") })
        assertEquals("one place makes lasting keys", listOf("AndroidFreshKeys.kt", "Recognisers.kt"), naming("""\bmakeLasting\("""))
        assertEquals(1, Regex("""\bkeys\.makeLasting\(""").findAll(sources.getValue("Recognisers.kt")).count())
        // The record of the phones is written by the one class that asks for the yes, and read by nobody beside it.
        assertEquals(listOf("RememberedPhones.kt"), naming("""SessionMemory\.phones\b"""))
        assertEquals(listOf("RememberedPhones.kt", "SealedPhones.kt"), naming("""\bplace\.write\(|PhonesRecord\.encode\("""))
        assertEquals("one memory for the pages, and for the reader that answers them", listOf("AnswerReading.kt"), naming("""\bRememberedPhones\(context\)"""))
        stands("the pages' checks are told beside it", "override fun told(): Told = told(memory)", sources.getValue("AnswerReading.kt"))
        stands("a check that nothing can be remembered of", "    fun result(): CheckResult = taken(recognises = false, known = null)", sources.getValue("AnswerReading.kt"))
    }

    /**
     * Two people may be looking at the page for the digits (ADR 0071, decision 8, as the maintainer decided it on 2027-01-01): it reads the setting "Keep nothing on this phone" nowhere, so
     * that its words, its buttons and their tags are one and the same. Behind the button the page without a choice stands in the place of each page that speaks of a new key, has no yes, and
     * names the setting after a tap on "Why?" alone, for a screen reader too, since what is not drawn is in no tree.
     */
    @Test
    fun theSettingIsNamedBehindATapAlone() {
        val pages = sources.getValue("SecondPhoneScreens.kt")
        fun body(source: String, head: String) = source.substringAfter(head).substringBefore("\n}\n").also { assertTrue(head, it.length in 200 until source.length / 2) }
        val digits = body(pages, "private fun DigitsPage(")
        for (word in listOf("Profile", "keepsNothing", "second_here_setting", "second_no_choice", "noChoice", "profile_")) assertFalse(word, word in digits)
        // By their indentation too, which a condition around them would change.
        val depth = digits.lines().filter { "second-choose" in it || "underTheDigits()" in it }
        assertEquals(
            "its words and its button, under no condition but the digits themselves",
            listOf(
                "                for (words in SecondPhoneWords.underTheDigits()) Words(words)",
                "                    Other(R.string.second_choice_open, \"second-choose\", enabled = digits is Question.Typed.Whole && idle) { if (digits is Question.Typed.Whole) flow.choose(digits.question) }",
            ),
            depth,
        )
        assertEquals("the setting is read once on the phone that is checked", 1, Regex("""\bProfile\.state\b""").findAll(pages).count())
        stands("for the pages that speak of a new key", "    if (keepsNothing && now.step in NEW_KEYS) {\n        NoChoicePage(flow, insets, onBack)\n        return\n    }\n", body(pages, "private fun CheckedPage("))
        stands("these three", "private val NEW_KEYS = setOf(Checked.Step.AS_NEW, Checked.Step.NOT_AS_KNOWN, Checked.Step.CHOICE)\n", pages)
        // The setting's name stands in one sentence, which one page draws, after the tap.
        assertEquals(listOf("SecondPhoneMemory.kt"), naming("""\bsecond_here_setting\b"""))
        val none = body(sources.getValue("SecondPhoneMemory.kt"), "internal fun NoChoicePage(")
        stands("closed as it opens", "    var asks by remember { mutableStateOf(false) }\n", none)
        stands("by its button alone", "                if (!asks) Other(R.string.second_why, \"second-why\") { asks = true }\n", none)
        assertEquals(1, Regex("""asks = true""").findAll(none).count())
        stands("the reason", "        item { Said(listOfNotNull(R.string.second_here_setting.takeIf { asks }), \"second-why-said\") }\n", none)
        stands("its way on", "                Main(R.string.second_for_now, \"second-for-now\", onClick = flow::forNow)\n", none)
        for (word in listOf("Yes", "recognise(", "second_choice_yes", "second_try_again", "second_list_unread")) assertFalse(word, word in none)
    }

    /**
     * A name that is typed for another phone is no word for this phone's keyboard to learn: in its suggestions it would outlive "Forget", whatever the setting says (the review of 3b, 7). And
     * what takes a whole list away stands apart from its entries, in place and look.
     */
    @Test
    fun theListsAndTheNameAreAsTheyWereReviewed() {
        val pages = sources.getValue("SecondPhoneMemory.kt")
        stands("the one field", "private fun NameField(name: MutableState<String>, enabled: Boolean) = NeverLearned {\n    OutlinedTextField(\n", pages)
        assertEquals(1, Regex("""\bOutlinedTextField\(""").findAll(pages).count())
        stands("nothing is put in its place", "keyboardOptions = KeyboardOptions(autoCorrectEnabled = false)", pages)
        val protected = sources.getValue("ProtectedContent.kt")
        stands("whatever the setting says", "fun NeverLearned(content: @Composable () -> Unit) = Learning({ false }, content)\n", protected)
        stands("as every other field under it", "        Learning({ !Profile.state.value }, content)\n", protected)
        stands("asked as the field opens", "request.createInputConnection(outAttributes).also { if (!may()) noLearning(outAttributes) }", protected)
        // The pair itself stands nowhere on a page, nor in a tag, which accessibility services read: the last digits that tell it from the others.
        stands("in its tag too", "Entry(stringResource(R.string.second_forget_one, isolateLtr(digits)), \"second-forget-\$digits\", idle, place.semantics { contentDescription = spoken }) { one = pair }\n", pages)
        stands("spoken", "val spoken = stringResource(R.string.second_forget_one, spokenDigits(digits))\n", pages)
        stands("the last ones", "val digits = SecondPhoneWords.ending(pair, pairs)\n", pages)
        assertEquals("beneath both lists", 2, Regex("""\n {12}item \{ ForgetAll\(idle\) \{ all = true } }\n""").findAll(pages).count())
        stands("apart from them", "= Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {\n    HorizontalDivider()\n    TextButton(onClick = onClick,", pages)
        assertEquals("each list is one, with its entries alone", 2, Regex("""\bEntries\(\w+(\.phones)?\) \{ \w+, place ->""").findAll(pages).count())
    }

    /**
     * ADR 0047: what is kept of a check goes as the setting "Keep nothing on this phone" is turned on, with every whole wipe, and at the next start where either was cut short. What these
     * lines call is RememberedPhonesTest's and RecognisersTest's, and what the sweep after a wipe takes is the registry's (WipeTest); that Android's own keys and file go, the emulator's check asks.
     */
    @Test
    fun whatIsKeptOfACheckGoesWithTheSettingAndWithAWipe() {
        val audit = sources.getValue("SessionMemory.kt")
        fun function(head: String) = audit.substringAfter(head).substringBefore("\n    }\n").also { assertTrue(head, it.length in 100..3_000) }
        stands("turned on", "        if (on) {\n", function("fun apply(context: Context) {"))
        stands("turned on", "            if (started) SecondPhoneKept.forget(context)\n", function("fun apply(context: Context) {").substringAfter("if (on) {").substringBefore("} else {"))
        val wipe = function("fun wipeIfPending(context: Context) {").substringBefore("Wipe.done(context, Stores.WIPE_AUDIT)")
        // Last of the stores, since it may wait for a key that is being made.
        assertTrue("wiped", wipe.trimEnd().endsWith("\n            SecondPhoneKept.forget(context)"))
        val receiver = File("src/main/java/org/visadahyu/datapavan/ProfileReceiver.kt").readText()
        for (line in listOf("Profile.ACTION_APPLY -> AuditProcess.apply(app)\n", "                        AuditProcess.wipeIfPending(app)\n")) stands("told by the app's own receiver", line, receiver)
        stands("and the memory of this process", "            SessionMemory.clear()\n", wipe)
        stands("the screen", "                        SessionMemory.clear()\n", function("private fun start(app: Context) {"))
        stands("at a start", "{ if (Profile.on(context)) SecondPhoneKept.forget(context) }", sources.getValue("SecondPhoneStart.kt"))
        stands("both of them", "fun forget(context: Context) = forget(SealedPhones.of(context)) { recognisersOnThisPhone(context).forgetAll() }", sources.getValue("SecondPhoneKept.kt"))
        stands("under the setting in memory alone", "{ if (Profile.on(context)) SessionPhones else SealedPhones.of(context) }", sources.getValue("RememberedPhones.kt"))
        stands("the key's tie to an unlocked phone", ".setUnlockedDeviceRequired(needsUnlocked(Build.VERSION.SDK_INT))\n", sources.getValue("SealedPhones.kt"))
        stands("under the setting no lasting key", "{ Profile.on(context) }, AndroidFreshKeys::meaning)", sources.getValue("AndroidFreshKeys.kt"))
    }

    /** What is remembered is in the folder that no backup takes, and the app lets Android back up nothing at all: neither to a cloud nor to another phone. */
    @Test
    fun nothingRememberedGoesIntoABackup() {
        stands("its folder", "File(context.noBackupFilesDir, Stores.REMEMBERED_PHONES.name)", sources.getValue("SealedPhones.kt"))
        assertEquals(Stores.Place.NO_BACKUP, Stores.REMEMBERED_PHONES.place)
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (line in listOf("android:allowBackup=\"false\"", "android:dataExtractionRules=\"@xml/data_extraction_rules\"", "android:fullBackupContent=\"@xml/backup_rules\"")) stands(line, line, manifest)
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        for (part in listOf(rules.substringAfter("<cloud-backup>").substringBefore("</cloud-backup>"), rules.substringAfter("<device-transfer>").substringBefore("</device-transfer>"), File("src/main/res/xml/backup_rules.xml").readText())) {
            for (domain in listOf("root", "file", "database", "sharedpref", "external", "device_root", "device_file", "device_database", "device_sharedpref")) {
                stands(domain, "<exclude domain=\"$domain\" path=\".\" />", part)
            }
            assertFalse("<include" in part)
        }
    }

    /** What outlives a page is in the state that Android keeps for it, never in a file; and the pages leave what is kept to the two flows. */
    @Test
    fun thePagesWriteNoFile() {
        val pages = listOf("CheckedFlow.kt", "CheckingFlow.kt", "SecondPhoneMemory.kt", "SecondPhoneScreens.kt", "SecondPhoneWords.kt")
        val writes = Regex("""\b(File|FileOutputStream|openFileOutput|getSharedPreferences|AppPreferences|Stores|writeText|writeBytes)\b""")
        for (page in pages) assertEquals(page, null, writes.find(sources.getValue(page))?.value)
        // The one file is the camera's photo, whose name alone is kept (SecondPhonePictures.kt).
        assertEquals(listOf("CheckedFlow.kt", "CheckingFlow.kt", "SecondPhoneScreens.kt"), naming("""\bsaved\(\)"""))
        assertEquals(1, Regex("""rememberSaveable\b.*mutableState""").findAll(sources.getValue("SecondPhonePictures.kt")).count())
        assertEquals(0, Regex("""rememberSaveable\b.*mutableState""").findAll(sources.getValue("SecondPhoneScreens.kt")).count())
        // A name, a pair and a result stay in this app's memory: the pages of what is remembered keep nothing in Android's.
        assertEquals(0, Regex("""\brememberSaveable\b""").findAll(sources.getValue("SecondPhoneMemory.kt")).count())
    }

    /**
     * The two flows end when their page tells them to, and no test here lays a page out: that each page does, on the checked phone whatever ends it, on the
     * checking one only where nobody comes back to it. The emulator's check sees both (scripts/verify-second-phone.sh).
     */
    @Test
    fun eachPageEndsItsFlow() {
        val pages = sources.getValue("SecondPhoneScreens.kt")
        fun page(name: String) = pages.substringAfter("private fun $name(").substringBefore("\n}\n").also { assertTrue(name, it.length in 200 until pages.length / 2) }
        assertTrue("WhenLeftForGood(flow) { if (model.checked === flow) model.end() }" in page("CheckedPage"))
        // Unless the page on Datapavan's mistakes stands over it (SayWrongPlacesTest).
        assertTrue("WhenLeftForGood(flow) { model.left(flow, isCovered()) }" in page("CheckingPage"))
        assertTrue("onDispose { if (leftForGood(activity, owner)) end() }" in sources.getValue("SecondPhonePictures.kt"))
    }

    /**
     * What Compose does with a page, and no test here can lay out, held to how it is written: nine changes of these lines were caught by no test (the review
     * of 2026-12-31, 12). SecondPhoneModelTest holds the two on the model, and the emulator's check walks most of the others.
     */
    @Test
    fun whatNoTestLaysOutStandsAsItWasReviewed() {
        val pages = sources.getValue("SecondPhoneScreens.kt")
        val pictures = sources.getValue("SecondPhonePictures.kt")
        stands("the typed digits outlive a rotation", "Checked.Step.DIGITS -> DigitsPage(now, flow, model.typed, insets, onLeave)", pages)
        stands("the typed digits outlive a rotation", "    var text by typed\n", pages)
        stands("the codes change by themselves", "flow.codes { later() }", pages)
        stands("and not for whom nothing is to move", "!ValueAnimator.areAnimatorsEnabled() || context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled", pages)
        stands("the screen stays on over a code", ".keepScreenOn()", pictures)
        stands("the awaited photo is not swept as the page comes back", "photos.deleteLeftovers(context, keep = waiting)", pictures)
        stands("the camera's grant is taken back first", "        waiting = null\n        photos.revoke(context, photos.uri(context, file))\n", pictures)
        stands("a photo goes to its reader", "if (photo != null) onPhoto(Picture(photo::close) { photo }) else if (taken) onPhoto(Picture { null })", pictures)
        stands("one photo at a time", "if (waiting != null) return@open", pictures)
    }

    /**
     * The live camera's permission (ADR 0071, decision 11): declared in the one manifest that the build adds to Basic alone, asked for by the one button, and given
     * back wherever no check is open. That no merged manifest of Advanced holds it is the build's own check (checkManifest, app/build.gradle.kts).
     */
    @Test
    fun theCameraIsBasicsAndAskedForAtScanAlone() {
        val manifests = File("src").walkTopDown().filter { it.name == "AndroidManifest.xml" }.toList() + File("../network/src/main/AndroidManifest.xml") + File("../shared/src/main/AndroidManifest.xml")
        val asking = Regex("<uses-permission[^>]*android\\.permission\\.CAMERA\"")
        assertEquals(listOf("src/camera/AndroidManifest.xml"), manifests.filter { asking.containsMatchIn(it.readText()) }.map { it.path })
        assertEquals(2, Regex("<uses-feature\\s+android:name=\"android\\.hardware\\.camera(\\.autofocus)?\"\\s+android:required=\"false\" />").findAll(File("src/camera/AndroidManifest.xml").readText()).count())
        val build = File("build.gradle.kts").readText()
        assertEquals(listOf("if (!advanced) variant.sources.manifests.addStaticManifestFile(cameraManifest)"), build.lines().map(String::trim).filter { "(cameraManifest)" in it })
        // The one question, behind the one button, and no other place that names the permission or the camera's own interface.
        assertEquals(listOf("LiveCamera.kt"), naming("""Manifest\.permission\.CAMERA\b(?! to Sensor)""").filter { it != "Collectors.kt" })
        assertEquals(listOf("LiveCamera.kt", "SecondPhoneCamera.kt"), naming("""\bCameraRight\.NAME\b|const val NAME = Manifest"""))
        assertEquals(listOf("LiveCamera.kt"), naming("""\bopenCamera\("""))
        assertEquals(listOf("SecondPhoneCamera.kt", "SecondPhoneScreens.kt"), naming("""\brememberCameraQuestion\("""))
        val pages = sources.getValue("SecondPhoneScreens.kt")
        stands("one button asks", "Main(R.string.second_scan, \"second-scan\", enabled = idle, onClick = scan)", pages)
        assertEquals("and nothing else", 2, Regex("""(?<!-)\bscan\b""").findAll(pages.substringAfter("private fun ReadPage(").substringBefore("\n}\n")).count())
        stands("a yes alone turns the camera on", "flow.toScan()", pages)
        // When it may go is CheckingFlowTest's and SecondPhoneModelTest's; that it goes as the app is left, and not at a drawing, stands here alone.
        stands("the app gives it back", "    GivesCameraBack(second)\n", sources.getValue("AuditScreens.kt"))
        stands(
            "as it is left, but for a rotation",
            "        if (!activity.isChangingConfigurations && (activity.isFinishing || ViewModelProvider(activity)[SecondPhoneModel::class.java].isOver(second))) CameraRight.giveBack(context)\n    }\n",
            sources.getValue("SecondPhoneCamera.kt"),
        )
        stands("told by Android and not by a drawing", "    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {\n", sources.getValue("SecondPhoneCamera.kt"))
        assertEquals("and nowhere else", listOf("LiveCamera.kt", "SecondPhoneCamera.kt"), naming("""\bgiveBack\("""))
        stands("as Android has it from 13 on", "if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && isDeclared && isHeld(context)) context.revokeSelfPermissionOnKill(NAME)", sources.getValue("LiveCamera.kt"))
    }

    /** An app that declares the permission and does not hold it may not open the camera app: no page offers that then, and where it happens all the same nothing breaks. */
    @Test
    fun theCameraAppIsOfferedWhereAndroidLetsItOpen() {
        val pages = sources.getValue("SecondPhoneScreens.kt")
        stands("the phone that checks", "if (held) Other(R.string.second_read_photo, ", pages)
        stands("the phone that is checked", "if (photographs) Other(R.string.second_photo, ", pages)
        stands("by what it may", "var photographs by remember(cameraIsHeld()) { mutableStateOf(CameraRight.opensCameraApp(context)) }", pages)
        stands("as Android has it", "fun opensCameraApp(context: Context): Boolean = !isDeclared || isHeld(context)", sources.getValue("LiveCamera.kt"))
        stands("a no that came since", "        } catch (_: SecurityException) {\n            waiting = null\n            PhotoFiles.abandon(file) { photos.revoke(context, uri) }\n            onRefused()\n", sources.getValue("SecondPhonePictures.kt"))
    }

    /** The camera is closed as Android pauses the screen, not at a drawing that a dark screen never makes; and with the focus of the window, and with the page. */
    @Test
    fun theCameraClosesWithItsPage() {
        val picture = sources.getValue("SecondPhoneCamera.kt")
        stands(
            "closed as the screen is paused, and with every part that it hangs on",
            "    LifecycleResumeEffect(camera, screen, isFront) {\n" +
                "        val live = screen?.takeIf { isFront }?.let { LiveCamera(context, camera, it.surface, onFrame, onEnd) }\n        onPauseOrDispose { live?.close() }\n    }\n",
            picture,
        )
        assertEquals("made there alone", listOf("LiveCamera.kt", "SecondPhoneCamera.kt"), naming("""\bLiveCamera\("""))
        assertEquals(1, Regex("""\bLiveCamera\(""").findAll(picture).count())
        stands("none of it in a screenshot", "setSecure(true)", picture)
        val pages = sources.getValue("SecondPhoneScreens.kt")
        stands("in front with the window", "val isFront = LocalWindowInfo.current.isWindowFocused\n", pages)
        stands("the picture is given it", "CameraPicture(camera, isFront, flow::frame)", pages)
        stands("the way back turns it off", "Checking.Step.SCAN -> flow.endScan()", pages)
        val camera = sources.getValue("LiveCamera.kt")
        for (line in listOf("            device?.close()\n", "if (isClosed) return device.close()", "            slot.close()\n", "            pictures?.close()\n")) stands(line, line, camera)
        for (line in listOf("request.addTarget(screen)", "request.addTarget(pictures.surface)", "request[CaptureRequest.CONTROL_AF_MODE] = it", "request[CaptureRequest.SCALER_CROP_REGION] = it")) stands(line, line, camera)
        stands("one camera without an answer does not stand for the others", "told { cameras.cameraIdList }.orEmpty().mapNotNull { id -> told { id to cameras.getCameraCharacteristics(id) } }", camera)
        stands("a size that the camera does not give beside the screen's is not the end", "            if (!isClosed) begin(session.device)\n", camera)
    }

    /** No frame is kept, written or logged, and the app's own process looks at none: it goes from the camera's memory into the shared one, and its place is told. */
    @Test
    fun noFrameIsKeptOrLookedAt() {
        val own = listOf("LiveCamera.kt", "ScanFrames.kt", "Aiming.kt", "SecondPhoneCamera.kt")
        val keeps = Regex("""\b(File|FileOutputStream|openFileOutput|FileDescriptor|Bitmap|BitmapFactory|MediaStore|MediaRecorder|Log|println|printStackTrace|Trace|Stores|QrFrames|QrPixels|JPEG|TEMPLATE_STILL_CAPTURE|PixelCopy)\b""")
        for (name in own) assertEquals(name, null, keeps.find(sources.getValue(name))?.value)
        // Three more places see every frame, in files that have pictures and results beside them: these functions alone.
        fun function(file: String, head: String) = sources.getValue(file).substringAfter(head).substringBefore("\n    }\n").also { assertTrue("$file: $head", it.length in 100..3_000) }
        val seeing = mapOf(
            "the isolated process" to function("SecondPhoneService.kt", "internal fun inFrame(").substringBefore("\n        }\n"), "the app's reader" to function("AnswerReading.kt", "override fun frame(frame: Frame)"),
            "the page's steps" to function("CheckingFlow.kt", "fun frame(frame: Frame, done: () -> Unit)"),
        )
        for ((where, body) in seeing) assertEquals(where, null, Regex(keeps.pattern.replace("|QrFrames|QrPixels", "") + "|\\b(add|addLast|addFirst|plusAssign|put|mutable\\w+)\\(|\\+=").find(body)?.value)
        assertEquals("nothing of the check is logged", emptyList<String>(), naming("""\b(Log\.\w+|println|printStackTrace)\(""").filter { it in File("src/main/java/org/visadahyu/datapavan/verifier").list().orEmpty().toSet() })
        stands("the process's own copy is overwritten, whatever came of it", "                brightness.fill(0)\n            }\n        }\n", sources.getValue("SecondPhoneService.kt"))
        // The one reader of frames runs in the isolated process, and nothing but the copy takes a byte of one.
        assertEquals("a photo's reader goes the same way, in the same process", listOf("QrPixels.kt", "SecondPhoneService.kt"), naming("""\bQrFrames\.read\("""))
        assertEquals(listOf("SecondPhoneService.kt"), naming("""\bQrPixels\.read\("""))
        assertEquals("the audit's parsers have one of their own", listOf("Parsers.kt", "ScanFrames.kt"), naming("""\bmapReadWrite\("""))
        assertEquals(listOf("LiveCamera.kt"), naming("""\bacquire(Latest|Next)Image\("""))
        val camera = sources.getValue("LiveCamera.kt")
        assertEquals("the brightness alone", listOf("planes[0]"), Regex("""\bplanes\b\S*""").findAll(camera).map { it.value }.toList())
        val memory = sources.getValue("ScanFrames.kt")
        stands("the reader's process may not write it", "check(memory.setProtect(OsConstants.PROT_READ))", memory)
        stands("wiped before it goes", "        seen.clear()\n        seen.put(ByteArray(room))\n        SharedMemory.unmap(seen)\n        memory.close()\n", memory)
        assertEquals("nothing is read back", 0, Regex("""\bseen\.(get|asReadOnlyBuffer|duplicate|array)\b|\brows\.get""").findAll(memory).count())
    }

    /** Why the camera went off, and what the last picture came to, stand above all else, and the page goes there (the review of 2027-01-01, 6). */
    @Test
    fun whatIsNewStandsFirst() {
        val page = sources.getValue("SecondPhoneScreens.kt").substringAfter("private fun ReadPage(").substringBefore("\n}\n")
        val items = page.substringAfter("insets, flow::toQuestion, list) {")
        val places = listOf("\"second-off\"", "\"second-count\"", "\"second-said\"", "\"second-refused\"", "SecondPhoneWords.beforeScanning(", "R.string.second_scan, \"second-scan\"", "R.string.second_read_how,", "\"second-read-pick\"").map(items::indexOf)
        assertEquals(places.sorted(), places)
        assertTrue("$places", places.first() > 0)
        stands("the page goes there", "if (said.isNotEmpty() || isRefused || now.off != null || now.have > 0) list.scrollToItem(0)", page)
    }

    /** What to do stands in words, which a screen reader speaks as they change, and in nothing else: no colour of its own, no sound, no shaking. */
    @Test
    fun theAimIsSaidInWords() {
        val page = sources.getValue("SecondPhoneScreens.kt").substringAfter("private fun ScanPage(").substringBefore("\n}\n")
        stands("spoken as it changes", "modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag(\"second-aim\"),", page)
        assertEquals("one place alone speaks", 1, Regex("liveRegion").findAll(page).count())
        assertEquals(null, Regex("""\b(color|colorScheme|Vibrator|performHapticFeedback|ToneGenerator|MediaPlayer|playSoundEffect)\b""").find(page + sources.getValue("SecondPhoneCamera.kt"))?.value)
    }

    private fun stands(what: String, line: String, source: String) = assertEquals(what, 1, Regex(Regex.escape(line)).findAll(source).count())

    /** A process that a stranger's answer took over must not read the audit's next APK. */
    @Test
    fun theAuditsParsersAreNotUsed() {
        val verifier = File("src/main/java/org/visadahyu/datapavan/verifier").list().orEmpty().toSet()
        assertTrue(verifier.size > 5)
        assertEquals(emptyList<String>(), naming("""\b(ParserService|IParser|Parsers)\b""").filter { it in verifier })
    }

    /** The switch that lets test answers count: read where the app asks and where the check is made, and nowhere set by hand. */
    @Test
    fun onlyTheTwoSidesReadTheLabsSwitch() {
        assertEquals(listOf("AnswerReading.kt", "RememberedPhones.kt", "SecondPhoneService.kt"), naming("""\bVerifierLab\b"""))
        assertEquals("the other switch, for what may be remembered", listOf("RememberedPhones.kt"), naming("""\bunlockedCounts\("""))
        assertEquals(emptyList<String>(), naming("""testAnswersCount\s*=\s*true"""))
        // The app only tells the process what the lab asks for: a release build's process has no such switch, whoever calls it.
        val service = sources.getValue("SecondPhoneService.kt")
        assertEquals(1, Regex("""testAnswersCount && VerifierLab\.TEST_ANSWERS_COUNT""").findAll(service).count())
        assertEquals(1, Regex("""\bchecked\(answer,""").findAll(service).count())
    }
}
