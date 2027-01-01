package org.visadahyu.datapavan.ui

import android.os.Build
import androidx.annotation.StringRes
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.audit.shownValue
import org.visadahyu.datapavan.safety.Edition
import org.visadahyu.datapavan.verifier.AnswerCodes
import org.visadahyu.datapavan.verifier.AnswerEdition
import org.visadahyu.datapavan.verifier.AnswerPacking
import org.visadahyu.datapavan.verifier.CheckResult
import org.visadahyu.datapavan.verifier.Checking
import org.visadahyu.datapavan.verifier.PictureFailure
import org.visadahyu.datapavan.verifier.PictureRead
import org.visadahyu.datapavan.verifier.WhyNot
import java.time.LocalDate

/** A part of a page of the check from a second phone, in the order in which [SecondPhoneWords] lists them; the pages draw them. */
internal sealed interface SecondItem {
    data class Heading(@StringRes val words: Int) : SecondItem

    /** A paragraph, its [value] set apart for the direction of the text. [alarm] gives it the error colour, which the phone's own page has for the same fact alone. */
    data class Line(@StringRes val words: Int, val value: String? = null, val alarm: Boolean = false) : SecondItem

    /** A line of a list. */
    data class Listed(@StringRes val words: Int) : SecondItem

    /** The maker and model of the other phone, large. */
    data class Model(val name: String) : SecondItem

    /** A value too long for a sentence, on a line of its own. */
    data class Key(@StringRes val words: Int, val key: String) : SecondItem

    /** That the answer is a test phone's, which a release build never takes: in a debug build alone, and so in no string. */
    data object Test : SecondItem
}

/**
 * The words of the check from a second phone (ADR 0071, decision 9 and "As built"): which stand on a page, and in what order. Three rules hold
 * for every result: none says that a phone is safe, what could not be made never looks like a result, and [R.string.second_limits] stands under
 * each. The care texts stand above everything that they speak of: before the start of either role, and above a result that is a serious sign.
 */
internal object SecondPhoneWords {
    /** The first page of the phone that is checked: what it is, what the other phone gets, and that it can still be left. */
    fun beforeAnswering(): List<SecondItem> = buildList {
        add(SecondItem.Line(R.string.second_safety_here))
        add(SecondItem.Line(R.string.second_intro))
        add(SecondItem.Line(R.string.second_needs_basic))
        add(SecondItem.Line(R.string.second_limits))
        add(SecondItem.Heading(R.string.second_learns_title))
        for (words in LEARNS) add(SecondItem.Listed(words))
        add(SecondItem.Line(R.string.second_learns_certificates))
        add(SecondItem.Line(R.string.second_learns_not))
        add(SecondItem.Line(R.string.second_consent))
    }

    /** The first page of the phone that checks. */
    fun beforeAsking(): List<SecondItem> =
        listOf(R.string.second_safety, R.string.second_intro_other, R.string.second_limits).map { SecondItem.Line(it) }

    /** What the other phone gets, as ADR 0071 lists it under "Privacy". */
    private val LEARNS = listOf(
        R.string.second_learns_lock, R.string.second_learns_system, R.string.second_learns_android, R.string.second_learns_model, R.string.second_learns_edition,
        R.string.second_learns_when,
    )

    /** Why the phone that is checked has no answer. */
    @StringRes
    fun noAnswer(why: IntegrityFailure): Int = when (why) {
        IntegrityFailure.FAILED -> R.string.second_failed
        IntegrityFailure.KEYS_UNAVAILABLE -> R.string.second_no_keys
        IntegrityFailure.UPDATE_REQUIRED -> R.string.second_update_needed
        IntegrityFailure.KEYS_REFUSED -> R.string.second_refused
    }

    /** Why no code of the answer came out of a picture, on the phone that checks. */
    @StringRes
    fun picture(why: PictureFailure): Int = when (why) {
        PictureFailure.NOT_A_PICTURE -> R.string.second_picture_unreadable
        PictureFailure.TOO_LARGE -> R.string.second_picture_large
        PictureFailure.NO_CODE -> R.string.second_read_none
        PictureFailure.NOT_OURS -> R.string.second_read_not_ours
        PictureFailure.TOO_SMALL -> R.string.second_scan_closer
        PictureFailure.NOT_STEADY -> R.string.second_scan_still
        PictureFailure.TOO_SLOW, PictureFailure.STOPPED -> R.string.second_read_stopped
    }

    /**
     * What stands above "Scan" on Android's API level [sdk]: what it does, what the camera is for, and what becomes of it afterwards. Where the camera is [held],
     * Android asks nothing any more.
     */
    fun beforeScanning(held: Boolean, sdk: Int): List<Int> = listOfNotNull(
        R.string.second_scan_how, R.string.second_scan_asks.takeIf { !held }, R.string.second_scan_uses,
        // What an app can give back, and what Android shows of its use.
        if (sdk >= Build.VERSION_CODES.TIRAMISU) R.string.second_scan_back else R.string.second_scan_stays,
        R.string.second_scan_trace.takeIf { sdk >= Build.VERSION_CODES.S },
    )

    /** What to do with the live camera, by what its frames come to; in two or three words where a person aims by them. A code that is new is told by its number. */
    @StringRes
    fun aim(read: PictureRead?): Int = when (read) {
        null -> R.string.second_scan_begins
        is PictureRead.Failed -> when (read.why) {
            PictureFailure.NO_CODE -> R.string.second_scan_none
            PictureFailure.TOO_SMALL -> R.string.second_scan_closer
            PictureFailure.NOT_STEADY -> R.string.second_scan_still
            // No frame that was looked at comes to one of these, and the scan ends with it ([CheckingFlow]).
            PictureFailure.NOT_A_PICTURE, PictureFailure.TOO_LARGE, PictureFailure.NOT_OURS, PictureFailure.TOO_SLOW, PictureFailure.STOPPED -> R.string.second_scan_stopped
        }
        is PictureRead.Code -> if (read.read == AnswerCodes.Read.NOT_OURS) R.string.second_scan_not_ours else read(read) ?: R.string.second_scan_still
    }

    /** Why the live camera was turned off, where it was not the user. Each is given the names of two buttons, "Larger codes" and "Choose pictures", for the one that needs them. */
    @StringRes
    fun off(off: Checking.Off): Int = when (off) {
        Checking.Off.IDLE -> R.string.second_scan_idle
        Checking.Off.STOPPED -> R.string.second_scan_stopped
        Checking.Off.NO_CAMERA -> R.string.second_scan_no_camera
    }

    /** The same on the phone that is checked, of a picture of the digits' code: no code was read before, and the digits can be typed. */
    @StringRes
    fun questionPicture(why: PictureFailure): Int = if (why.losesCodes) R.string.second_photo_stopped else picture(why)

    /** What a picture of a code came to, where there is something to say: the count says it of a new one. */
    @StringRes
    fun read(read: PictureRead): Int? = when (read) {
        is PictureRead.Failed -> picture(read.why)
        is PictureRead.Code -> when (read.read) {
            AnswerCodes.Read.NEW -> null
            AnswerCodes.Read.KNOWN -> R.string.second_read_known
            AnswerCodes.Read.OF_ANOTHER_ANSWER -> R.string.second_read_other
            AnswerCodes.Read.NOT_OURS -> R.string.second_read_not_ours
            AnswerCodes.Read.DO_NOT_FIT -> R.string.second_read_again
        }
    }

    /** What to say of several pictures picked at once: each thing once, in their order, and not that one was known where another was new; and last, where codes from before are [lost]. */
    fun read(reads: List<PictureRead>, lost: Boolean = false): List<Int> {
        val isNew = reads.any { it is PictureRead.Code && it.read == AnswerCodes.Read.NEW }
        return reads.mapNotNull(::read).distinct().filterNot { isNew && it == R.string.second_read_known } + listOfNotNull(R.string.second_read_lost.takeIf { lost })
    }

    /** The title of a result's page. */
    @StringRes
    fun title(result: CheckResult): Int = when (result) {
        is CheckResult.Facts -> R.string.second_first_title
        is CheckResult.NotMade -> R.string.second_not_made_title
    }

    /** A result, under its title, on [today]. */
    fun result(result: CheckResult, today: LocalDate): List<SecondItem> = when (result) {
        is CheckResult.Facts -> facts(result, today)
        is CheckResult.NotMade -> notMade(result)
    }

    private fun facts(facts: CheckResult.Facts, today: LocalDate): List<SecondItem> = buildList {
        // A system with a key of its own is one too, until the reader knows who installed it.
        val serious = !facts.deviceLocked || facts.verifiedBoot != MAKERS_SYSTEM
        if (serious) add(SecondItem.Line(R.string.second_safety))
        if (facts.test) add(SecondItem.Test)
        val model = facts.model
        if (model == null) {
            add(SecondItem.Line(R.string.second_model_none))
        } else {
            add(SecondItem.Model("${shownValue(model.manufacturer)} ${shownValue(model.name)}"))
            add(SecondItem.Line(R.string.second_model_ask))
        }
        add(SecondItem.Heading(R.string.second_says))
        addAll(start(facts))
        facts.osVersion?.let(::version)?.let { add(SecondItem.Line(R.string.second_android, it)) }
        facts.osPatchLevel?.let { add(SecondItem.Line(R.string.device_patch, yearMonth(it))) }
        facts.vendorPatchLevel?.let { add(SecondItem.Line(R.string.device_vendor_patch, yearMonth(it))) }
        facts.bootPatchLevel?.let { add(SecondItem.Line(R.string.second_boot_patch, yearMonth(it))) }
        // The hardware says neither: the edition is the word of the other phone's system, and the list is this phone's own.
        add(SecondItem.Heading(R.string.second_about_title))
        add(SecondItem.Line(R.string.second_answered_by, edition(facts.edition).words))
        revocationListLine(facts.withdrawnKeysOf, facts.osPatchLevel, today).let { (words, date) -> add(SecondItem.Line(words, date)) }
        add(SecondItem.Line(R.string.second_first))
        if (model != null && isPixel(model)) add(SecondItem.Line(R.string.second_pixel))
        add(SecondItem.Line(R.string.second_limits))
        add(SecondItem.Line(if (serious) R.string.second_next_warning else R.string.second_next_locked))
    }

    /** How the system was started. One warning stands for one fact: what an unlocked phone starts is never verified as the maker's, so that is not said beside it. */
    private fun start(facts: CheckResult.Facts): List<SecondItem> = when {
        !facts.deviceLocked -> listOf(SecondItem.Line(R.string.second_unlocked, alarm = true))
        facts.verifiedBoot == MAKERS_SYSTEM -> listOf(SecondItem.Line(R.string.second_locked), SecondItem.Line(R.string.second_makers))
        facts.verifiedBoot == OWN_KEY ->
            listOf(SecondItem.Line(R.string.second_locked), SecondItem.Line(R.string.second_own_key), SecondItem.Key(R.string.device_boot_key, facts.bootKey))
        else -> listOf(SecondItem.Line(R.string.second_not_verified, alarm = true))
    }

    /** `verifiedBoot` as [CheckResult.Facts] has it. */
    private const val MAKERS_SYSTEM = 0
    private const val OWN_KEY = 1

    private fun notMade(result: CheckResult.NotMade): List<SecondItem> = buildList {
        // Above a serious warning, and above whatever a changed system can cause too.
        val after = after(result.why)
        if (after != R.string.second_not_made_means) add(SecondItem.Line(R.string.second_safety))
        add(why(result))
        add(SecondItem.Line(after))
        add(SecondItem.Line(R.string.second_limits))
    }

    /** The reason, in one text. */
    fun why(result: CheckResult.NotMade): SecondItem.Line {
        val date = result.listsOf?.toString()
        return when (result.why) {
            WhyNot.UNREADABLE -> SecondItem.Line(R.string.second_why_unreadable)
            WhyNot.READER_STOPPED -> SecondItem.Line(R.string.second_why_reader_stopped)
            // The phone with the older version is the one that needs the update.
            WhyNot.OTHER_FORMAT -> SecondItem.Line(if ((result.format ?: 0) > AnswerPacking.FORMAT) R.string.second_why_newer else R.string.second_why_older)
            WhyNot.KIND_TO_COME -> SecondItem.Line(R.string.second_why_newer)
            WhyNot.ANOTHER_QUESTION -> SecondItem.Line(R.string.second_why_another_question)
            WhyNot.ANSWERED_ALREADY -> SecondItem.Line(R.string.second_why_answered_already)
            WhyNot.TOO_LATE -> SecondItem.Line(R.string.second_why_too_late)
            WhyNot.FORGED -> SecondItem.Line(R.string.second_why_forged)
            WhyNot.BROKEN_CHAIN -> SecondItem.Line(if (date == null) R.string.second_why_broken_chain_undated else R.string.second_why_broken_chain, date)
            WhyNot.WITHDRAWN -> SecondItem.Line(R.string.second_why_withdrawn)
            WhyNot.OUT_OF_DATE -> SecondItem.Line(R.string.second_why_out_of_date)
            WhyNot.OTHER_ROOT -> SecondItem.Line(if (date == null) R.string.second_why_other_root_undated else R.string.second_why_other_root, date)
            WhyNot.TEST_KEY -> SecondItem.Line(R.string.second_why_test_key)
            WhyNot.NO_HARDWARE -> SecondItem.Line(R.string.second_why_no_hardware)
            WhyNot.APP_NOT_TOLD -> SecondItem.Line(R.string.second_why_app_not_told)
            WhyNot.ANOTHER_APP -> SecondItem.Line(R.string.second_why_another_app)
            WhyNot.ANOTHER_SIGNER -> SecondItem.Line(R.string.second_why_another_signer)
            WhyNot.LEAKED_SIGNER -> SecondItem.Line(R.string.second_why_leaked_signer)
            WhyNot.STATE_NOT_TOLD -> SecondItem.Line(R.string.second_why_state_not_told)
            // No page is told one of these yet, since none remembers a phone: an answer with a lasting key is KIND_TO_COME there. They get words of their own with the pages that do.
            WhyNot.KEY_UNFIT, WhyNot.NOT_TIED, WhyNot.TWO_STATEMENTS, WhyNot.NOTHING_REMEMBERED, WhyNot.ANOTHER_KEY, WhyNot.MEMORY_CLOSED -> SecondItem.Line(R.string.second_why_unreadable)
            WhyNot.FAILED_HERE -> SecondItem.Line(R.string.second_why_failed_here)
        }
    }

    /** What the reason means for the phone that was to be checked: nothing, that it stays open, a warning, or something about the app that answered alone. */
    @StringRes
    private fun after(why: WhyNot): Int = when (why) {
        WhyNot.UNREADABLE, WhyNot.OTHER_FORMAT, WhyNot.KIND_TO_COME, WhyNot.ANOTHER_QUESTION, WhyNot.ANSWERED_ALREADY, WhyNot.TOO_LATE, WhyNot.OUT_OF_DATE,
        WhyNot.APP_NOT_TOLD, WhyNot.LEAKED_SIGNER, WhyNot.FAILED_HERE, WhyNot.NOTHING_REMEMBERED, WhyNot.ANOTHER_KEY, WhyNot.MEMORY_CLOSED,
        -> R.string.second_not_made_means
        WhyNot.READER_STOPPED, WhyNot.BROKEN_CHAIN, WhyNot.WITHDRAWN, WhyNot.OTHER_ROOT, WhyNot.TEST_KEY, WhyNot.NO_HARDWARE, WhyNot.STATE_NOT_TOLD,
        -> R.string.second_not_made_open
        WhyNot.FORGED, WhyNot.KEY_UNFIT, WhyNot.NOT_TIED, WhyNot.TWO_STATEMENTS -> R.string.second_not_made_warns
        WhyNot.ANOTHER_APP, WhyNot.ANOTHER_SIGNER -> R.string.second_not_made_app
    }

    /** Android's version as it is written, "16" or "15.1", from the hardware's `MMmmpp`; null where that names none. */
    private fun version(number: Int): String? =
        listOf(number / 10_000, number / 100 % 100, number % 100).takeIf { it[0] > 0 }?.dropLastWhile { it == 0 }?.joinToString(".")

    private fun edition(edition: AnswerEdition): Edition = when (edition) {
        AnswerEdition.BASIC -> Edition.BASIC
        AnswerEdition.PLAY -> Edition.PLAY
        AnswerEdition.ADVANCED -> Edition.ADVANCED
    }

    private fun isPixel(model: CheckResult.Model) = model.manufacturer.equals("Google", ignoreCase = true) && model.name.startsWith("Pixel")
}
