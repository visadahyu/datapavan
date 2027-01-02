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
import org.visadahyu.datapavan.verifier.Change
import org.visadahyu.datapavan.verifier.CheckResult
import org.visadahyu.datapavan.verifier.Checked
import org.visadahyu.datapavan.verifier.Checking
import org.visadahyu.datapavan.verifier.Held
import org.visadahyu.datapavan.verifier.How
import org.visadahyu.datapavan.verifier.MayRemember
import org.visadahyu.datapavan.verifier.PhoneState
import org.visadahyu.datapavan.verifier.PictureFailure
import org.visadahyu.datapavan.verifier.PictureRead
import org.visadahyu.datapavan.verifier.Recognisers
import org.visadahyu.datapavan.verifier.RememberedPhone
import org.visadahyu.datapavan.verifier.RememberedPhones
import org.visadahyu.datapavan.verifier.Told
import org.visadahyu.datapavan.verifier.Unrecognised
import org.visadahyu.datapavan.verifier.Value
import org.visadahyu.datapavan.verifier.WhyNot
import java.time.LocalDate

/** A part of a page of the check from a second phone, in the order in which [SecondPhoneWords] lists them; the pages draw them. */
internal sealed interface SecondItem {
    data class Heading(@StringRes val words: Int) : SecondItem

    /**
     * A paragraph, its [value] set apart for the direction of the text, or with the [names] of buttons and pages in it. [alarm] gives it the error colour, which the phone's own page has
     * for the same fact alone.
     */
    data class Line(@StringRes val words: Int, val value: String? = null, val alarm: Boolean = false, val names: List<Int> = emptyList()) : SecondItem

    /** A paragraph with [digits] in it that are compared one by one: a screen reader spells them, and does not read them as a number. */
    data class Digits(@StringRes val words: Int, val digits: String) : SecondItem

    /** A phone that is remembered, by the [name] that it was given or else by its [number]. */
    data class Phone(val name: String?, val number: Int) : SecondItem {
        constructor(phone: RememberedPhone) : this(phone.name, phone.number)
    }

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
        listOf(R.string.second_safety, R.string.second_intro_other, R.string.second_limits).map { SecondItem.Line(it) } + SecondItem.Line(R.string.second_start_known, names = listOf(R.string.second_phones))

    /** Above all else there, where a result was on the page that this phone does not keep once it was closed: what happened, and where a phone that is remembered is checked again. */
    fun gone() = SecondItem.Line(R.string.second_result_gone, names = listOf(R.string.second_phones))

    /** What the other phone gets, as ADR 0071 lists it under "Privacy". */
    private val LEARNS = listOf(
        R.string.second_learns_lock, R.string.second_learns_system, R.string.second_learns_android, R.string.second_learns_model, R.string.second_learns_edition,
        R.string.second_learns_when,
    )

    /** Why there is none on the page that says so: the hardware's reason, or that nobody could say yet whether the phone that asks can recognise this one. */
    @StringRes
    fun noAnswer(now: Checked): Int? = if (now.untold) R.string.second_list_unread else now.why?.let(::noAnswer)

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
    fun beforeScanning(held: Boolean, sdk: Int): List<SecondItem.Line> = listOfNotNull(
        SecondItem.Line(R.string.second_scan_how, names = listOf(R.string.second_scan)), SecondItem.Line(R.string.second_scan_asks).takeIf { !held }, SecondItem.Line(R.string.second_scan_uses),
        // What an app can give back, and what Android shows of its use. Given back for sure is after "Done" alone: with a result that cannot come back it stays (CheckingFlow.isOver).
        if (sdk >= Build.VERSION_CODES.TIRAMISU) SecondItem.Line(R.string.second_scan_back, names = listOf(R.string.second_done)) else SecondItem.Line(R.string.second_scan_stays),
        SecondItem.Line(R.string.second_scan_trace).takeIf { sdk >= Build.VERSION_CODES.S },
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

    /** The title of a result's page: each kind has its own, which a screen reader says first. */
    @StringRes
    fun title(told: Told): Int = when (told) {
        is Told.NotMade -> R.string.second_not_made_title
        is Told.First -> R.string.second_first_title
        is Told.NoChange -> R.string.second_no_change_title
        is Told.Changed -> R.string.second_changed_title
        is Told.NotRecognised -> R.string.second_not_recognised_title
    }

    /** A result, under its title, on [today]. */
    fun result(told: Told, today: LocalDate): List<SecondItem> = when (told) {
        is Told.NotMade -> notMade(told.result)
        is Told.First -> facts(told.facts, today, about = first(told))
        is Told.NoChange -> facts(told.facts, today, lead = noChange(told, today), about = beside(told))
        is Told.Changed -> facts(told.facts, today, warning = R.string.second_next_warning, lead = changed(told, today), about = listOf(SecondItem.Line(R.string.second_same_key)) + newer(told.differences.newer))
        is Told.NotRecognised -> notRecognised(told, today)
    }

    private fun first(told: Told.First): List<SecondItem> = when {
        told.facts.tied != null -> listOf(SecondItem.Line(R.string.second_first_yet))
        else -> listOf(SecondItem.Line(R.string.second_first), SecondItem.Line(R.string.second_first_how, names = listOf(R.string.second_choice_open)))
    }

    private fun noChange(told: Told.NoChange, today: LocalDate): List<SecondItem> = buildList {
        addAll(compared(told.phone))
        add(lastOr(told.phone, today, R.string.second_no_change_from, R.string.second_no_change))
        if (!told.isWritten) add(SecondItem.Line(R.string.second_not_written))
    }

    /**
     * The line [from] with the day of the check that this one was held against, and no "since": what was found in between and not accepted is not in what is remembered. And [without] it where that
     * day has not come, by a clock that was wrong then.
     */
    private fun lastOr(phone: RememberedPhone, today: LocalDate, @StringRes from: Int, @StringRes without: Int): SecondItem =
        phone.last.takeIf { it <= today }?.let { SecondItem.Line(from, it.toString()) } ?: SecondItem.Line(without)

    private fun beside(told: Told.NoChange): List<SecondItem> = listOf(SecondItem.Line(R.string.second_same_key)) + newer(told.newer)

    /** Which of the phones that are remembered the answer was held against. */
    private fun compared(phone: RememberedPhone) = listOf(SecondItem.Line(R.string.second_compared), SecondItem.Phone(phone))

    /** What only an update makes: quietly, among what is said about the check. */
    private fun newer(values: List<Value>): List<SecondItem> = if (values.isEmpty()) emptyList() else listOf(SecondItem.Line(R.string.second_newer)) + values.map { SecondItem.Listed(name(it)) }

    private fun changed(told: Told.Changed, today: LocalDate): List<SecondItem> =
        compared(told.phone) + lastOr(told.phone, today, R.string.second_changed_from, R.string.second_changed) + changes(told.phone.state, PhoneState(told.facts), told.differences.changes) +
            SecondItem.Line(R.string.second_changed_means)

    private fun notRecognised(told: Told.NotRecognised, today: LocalDate): List<SecondItem> {
        val facts = told.facts
        val lead = compared(told.phone) + SecondItem.Line(why(told.why), names = if (told.why == Unrecognised.ANOTHER_KEY) AS_NEW else emptyList())
        val changes = told.differences?.changes.orEmpty()
        // That nothing differs is not said: it would read like a result of its own, and says nothing of a phone that was not recognised.
        val beside = if (facts == null || changes.isEmpty()) emptyList() else listOf(SecondItem.Heading(R.string.second_beside)) + changes(told.phone.state, PhoneState(facts), changes)
        val means = SecondItem.Line(R.string.second_not_recognised_means)
        if (facts != null) return facts(facts, today, warning = R.string.second_next_unknown, lead = lead + beside + means)
        return listOf(SecondItem.Line(R.string.second_safety)) + lead + means + SecondItem.Line(R.string.second_limits) + SecondItem.Line(R.string.second_next_unknown)
    }

    /** In what the other phone was not the one that is remembered, with the ways in which that comes about. */
    @StringRes
    private fun why(why: Unrecognised): Int = when (why) {
        Unrecognised.FOR_NOW_ONLY -> R.string.second_not_for_now
        Unrecognised.NEW_KEY -> R.string.second_not_new_key
        Unrecognised.ANOTHER_KEY -> R.string.second_not_another_key
        Unrecognised.OTHER_HARDWARE -> R.string.second_not_hardware
        Unrecognised.OTHER_APP -> R.string.second_not_app
    }

    /** What to tap on the other phone, so that this one can remember it by its new key. */
    private val AS_NEW = listOf(R.string.second_as_new, R.string.second_choice_open)

    /** Each of [changes] by itself, from what was said [before] to what is said [now]: another value first, then what is older, and last what is told no more. */
    private fun changes(before: PhoneState, now: PhoneState, changes: List<Change>): List<SecondItem> = buildList {
        for (change in changes) if (change.how == How.OTHER) {
            add(SecondItem.Line(other(change.value)))
            if (change.value == Value.BOOT_KEY) {
                add(SecondItem.Key(R.string.second_change_key_before, before.bootKey))
                // Where a system has a key of its own, it stands with what the hardware says.
                if (!now.deviceLocked || now.verifiedBoot != OWN_KEY) add(SecondItem.Key(R.string.device_boot_key, now.bootKey))
            }
        }
        val older = changes.filter { it.how == How.OLDER }
        if (older.isNotEmpty()) {
            add(SecondItem.Heading(R.string.second_older))
            for (change in older) {
                addAll(listOfNotNull(number(change.value, now), number(change.value, before)?.value?.let { SecondItem.Line(R.string.second_before, it) }))
            }
            add(SecondItem.Line(R.string.second_older_why))
        }
        val untold = changes.filter { it.how == How.NOT_TOLD }
        if (untold.isNotEmpty()) {
            add(SecondItem.Heading(R.string.second_untold))
            for (change in untold) add(SecondItem.Listed(name(change.value)))
            add(SecondItem.Line(R.string.second_untold_why))
        }
    }

    /** What it means that a value is another one. Those that are versions are older or newer, and never simply another. */
    @StringRes
    private fun other(value: Value): Int = when (value) {
        Value.LOCK_STATE -> R.string.second_change_lock
        Value.BOOT_STATE -> R.string.second_change_start
        Value.BOOT_KEY -> R.string.second_change_key
        Value.CHIP -> R.string.second_change_chip
        Value.EDITION -> R.string.second_change_edition
        Value.MODEL -> R.string.second_change_model
        Value.ANDROID, Value.SYSTEM_PATCH, Value.VENDOR_PATCH, Value.BOOT_PATCH, Value.BOOT_HASH -> R.string.second_change_build
    }

    /** What a value is called that is newer, or told no more. The first five are always told. */
    @StringRes
    private fun name(value: Value): Int = when (value) {
        Value.ANDROID -> R.string.second_value_android
        Value.SYSTEM_PATCH -> R.string.second_value_patch
        Value.VENDOR_PATCH -> R.string.second_value_vendor
        Value.BOOT_PATCH -> R.string.second_value_boot
        Value.MODEL -> R.string.second_value_model
        Value.LOCK_STATE, Value.BOOT_STATE, Value.BOOT_KEY, Value.CHIP, Value.EDITION, Value.BOOT_HASH -> R.string.second_value_build
    }

    /** A version or a patch level of [state] as its own line; null for any other value, and where it was not told. */
    private fun number(value: Value, state: PhoneState): SecondItem.Line? = when (value) {
        Value.ANDROID -> state.osVersion?.let(::version)?.let { SecondItem.Line(R.string.second_android, it) }
        Value.SYSTEM_PATCH -> state.osPatchLevel?.let { SecondItem.Line(R.string.device_patch, yearMonth(it)) }
        Value.VENDOR_PATCH -> state.vendorPatchLevel?.let { SecondItem.Line(R.string.device_vendor_patch, yearMonth(it)) }
        Value.BOOT_PATCH -> state.bootPatchLevel?.let { SecondItem.Line(R.string.second_boot_patch, yearMonth(it)) }
        else -> null
    }

    private val NUMBERS = listOf(Value.ANDROID, Value.SYSTEM_PATCH, Value.VENDOR_PATCH, Value.BOOT_PATCH)

    /**
     * What the hardware says, with what the check came to above it as its [lead], and what there is to say [about] it. [warning] is the last sentence where the result may be a serious sign
     * by itself: nobody is known to have changed a phone that was only not recognised, and its owner may be reading along.
     */
    private fun facts(
        facts: CheckResult.Facts, today: LocalDate, @StringRes warning: Int? = null, lead: List<SecondItem> = emptyList(), about: List<SecondItem> = emptyList(),
    ): List<SecondItem> = buildList {
        // A system with a key of its own is one too, until the reader knows who installed it.
        val isOdd = !facts.deviceLocked || facts.verifiedBoot != MAKERS_SYSTEM
        val serious = isOdd || warning != null
        val state = PhoneState(facts)
        if (serious) add(SecondItem.Line(R.string.second_safety))
        if (facts.test) add(SecondItem.Test)
        addAll(lead)
        val model = facts.model
        if (model == null) {
            add(SecondItem.Line(R.string.second_model_none))
        } else {
            add(SecondItem.Model("${shownValue(model.manufacturer)} ${shownValue(model.name)}"))
            add(SecondItem.Line(R.string.second_model_ask))
        }
        add(SecondItem.Heading(R.string.second_says))
        addAll(start(state))
        addAll(NUMBERS.mapNotNull { number(it, state) })
        // The hardware says neither: the edition is the word of the other phone's system, and the list is this phone's own.
        add(SecondItem.Heading(R.string.second_about_title))
        add(SecondItem.Line(R.string.second_answered_by, edition(facts.edition).words))
        revocationListLine(facts.withdrawnKeysOf, facts.osPatchLevel, today).let { (words, date) -> add(SecondItem.Line(words, date)) }
        addAll(about)
        if (model != null && isPixel(model)) add(SecondItem.Line(R.string.second_pixel))
        add(SecondItem.Line(R.string.second_limits))
        add(SecondItem.Line(warning ?: if (isOdd) R.string.second_next_warning else R.string.second_next_locked))
    }

    /** How the system was started. One warning stands for one fact: what an unlocked phone starts is never verified as the maker's, so that is not said beside it. */
    private fun start(facts: PhoneState): List<SecondItem> = when {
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
            WhyNot.KEY_UNFIT -> SecondItem.Line(R.string.second_why_key_unfit)
            WhyNot.NOT_TIED -> SecondItem.Line(R.string.second_why_not_tied)
            WhyNot.TWO_STATEMENTS -> SecondItem.Line(R.string.second_why_two_statements)
            // Beside a phone that is remembered the second is none of these, but "not recognised" (Told).
            WhyNot.NOTHING_REMEMBERED, WhyNot.ANOTHER_KEY -> SecondItem.Line(R.string.second_why_nothing_remembered, names = listOf(R.string.second_as_new))
            WhyNot.MEMORY_CLOSED -> SecondItem.Line(R.string.second_why_memory_closed)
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

    /** Under the result [told]: the offer to remember the phone, or to remember it anew, or why it cannot be. Nothing where there is nothing to offer. [isShort] where this phone keeps nothing longer than its screen is on. */
    fun offer(told: Told, isShort: Boolean): List<SecondItem> {
        val (facts, mayRemember) = when (told) {
            is Told.First -> told.facts to told.mayRemember
            is Told.Changed -> told.facts to told.mayRemember
            is Told.NotRecognised -> told.facts to told.mayRemember
            is Told.NoChange, is Told.NotMade -> return emptyList()
        }
        val short = listOfNotNull(SecondItem.Line(R.string.second_remember_short).takeIf { isShort })
        return when (mayRemember) {
            MayRemember.NO_LASTING_KEY -> emptyList()
            MayRemember.NOT_VOUCHED_FOR -> listOfNotNull(
                SecondItem.Line(if (facts?.deviceLocked == true) R.string.second_not_kept_unverified else R.string.second_not_kept_unlocked),
                // Said of a phone that is remembered, the line above would read as if it was forgotten.
                SecondItem.Line(R.string.second_not_kept_stays).takeIf { told !is Told.First },
            )
            MayRemember.YES -> when (told) {
                is Told.First -> listOf(SecondItem.Heading(R.string.second_remember_title), SecondItem.Line(R.string.second_remember_use), SecondItem.Line(R.string.second_remember_kept)) + short +
                    listOf(SecondItem.Line(R.string.second_remember_seen), SecondItem.Line(R.string.second_remember_undo, names = listOf(R.string.second_phones)))
                // A new key ends what the old one could tell. Where the same key answered, from another part of the hardware or another edition, there is no new one.
                else -> listOf(
                    SecondItem.Heading(R.string.second_remember_now_title),
                    SecondItem.Line(if (facts?.tied is CheckResult.Tied.New) R.string.second_remember_anew else R.string.second_remember_changed),
                ) + short
            }
        }
    }

    /** Whether a button stands under the [offer]. */
    fun isOffered(told: Told): Boolean = when (told) {
        is Told.First -> told.mayRemember
        is Told.Changed -> told.mayRemember
        is Told.NotRecognised -> told.mayRemember
        is Told.NoChange, is Told.NotMade -> MayRemember.NO_LASTING_KEY
    } == MayRemember.YES

    /** What became of the yes, above the name that the phone has now where it is remembered. */
    @StringRes
    fun remembering(became: RememberedPhones.Remembering): Int = when (became) {
        RememberedPhones.Remembering.DONE -> R.string.second_remembered
        RememberedPhones.Remembering.REFUSED -> R.string.second_remember_refused
        RememberedPhones.Remembering.FULL -> R.string.second_remember_full
        RememberedPhones.Remembering.FAILED -> R.string.second_remember_failed
    }

    /**
     * The last digits by which [pair] is told from every other of [all], the entries of one list: two, and more only where another one ends the same. All five are the pair itself, by which
     * anybody at the open phone can compose a question, and be told the day that the list of who can recognise this phone leaves out (the review of 3b, 10).
     */
    fun ending(pair: String, all: Collection<String>): String = (LEAST until pair.length).map(pair::takeLast).firstOrNull { end -> all.none { it != pair && it.endsWith(end) } } ?: pair

    private const val LEAST = 2

    /**
     * The page of a [phone] that is remembered, one of [all]: since when it is, of which check the rest is, and what is kept of it in words. Nothing there speaks of what came since.
     */
    fun phone(phone: RememberedPhone, all: List<RememberedPhone>, today: LocalDate): List<SecondItem> = buildList {
        for ((words, day) in listOf(R.string.second_phone_first to phone.first, R.string.second_phone_last to phone.last)) if (day <= today) add(SecondItem.Line(words, day.toString()))
        add(SecondItem.Heading(R.string.second_phone_kept))
        phone.state.model?.let { add(SecondItem.Model("${shownValue(it.manufacturer)} ${shownValue(it.name)}")) }
        addAll(start(phone.state))
        addAll(NUMBERS.mapNotNull { number(it, phone.state) })
        add(SecondItem.Line(R.string.second_answered_by, edition(phone.state.edition).words))
        add(SecondItem.Line(R.string.second_phone_key))
        add(SecondItem.Digits(R.string.second_phone_digits, ending(phone.pair, all.map { it.pair })))
    }

    /** Why what is remembered cannot be read, where it cannot. */
    @StringRes
    fun unread(held: Held): Int? = when (held) {
        is Held.Phones -> null
        Held.Closed -> R.string.second_closed
        Held.Lost -> R.string.second_lost
    }

    /** Under the digits, whatever the setting "Keep nothing on this phone" says: what "Go on" does, and what the button beneath is for. */
    fun underTheDigits(): List<SecondItem> = listOf(SecondItem.Line(R.string.second_now_only), SecondItem.Line(R.string.second_choice_help))

    /** Behind that button, where this phone keeps nothing: that there is no choice, and that nothing is lost by it. The reason is none of it. */
    fun noChoice() = SecondItem.Line(R.string.second_no_choice)

    /** The page that says what it means to let the other phone recognise this one; [renews] where it could already. */
    fun choice(renews: Boolean): List<SecondItem> = listOfNotNull(
        SecondItem.Line(R.string.second_choice_help), SecondItem.Line(R.string.second_choice_made), SecondItem.Line(R.string.second_choice_seen), SecondItem.Line(R.string.second_choice_other),
        SecondItem.Line(R.string.second_choice_renews, names = listOf(R.string.second_remember_now)).takeIf { renews }, SecondItem.Line(R.string.second_choice_undo, names = LIST),
        SecondItem.Line(R.string.second_choice_free),
    )

    /** The page of the two ways of a new phone. [isEnded] where the key that there was does not work: then nothing is said of what it could still do. */
    fun asNew(isEnded: Boolean) = SecondItem.Line(if (isEnded) R.string.second_not_known else R.string.second_as_new_now)

    /** Under the codes: what the other phone can know this one by once it has read them. For now only that was said on the page before. */
    fun showing(kept: Checked.Kept): SecondItem.Line? = when (kept) {
        Checked.Kept.NOTHING -> null
        Checked.Kept.NEW_KEY -> SecondItem.Line(R.string.second_showing_new)
        Checked.Kept.AS_BEFORE -> SecondItem.Line(R.string.second_showing_known)
    }

    /** Above the list of the phones that can recognise this one: what stands there, and what does not. Nothing over a list without an entry, whose one sentence is the answer. */
    fun recognisers(pairs: List<String>?): List<SecondItem> =
        if (pairs.isNullOrEmpty()) emptyList() else listOf(SecondItem.Line(R.string.second_list_intro), SecondItem.Line(R.string.second_list_left))

    /** In the place of its entries, where it has none: that there is no such phone, or that the keystore does not say ([pairs] null), which is never told as none. */
    @StringRes
    fun noRecognisers(pairs: List<String>?): Int? = if (pairs == null) R.string.second_list_unread else R.string.second_list_none.takeIf { pairs.isEmpty() }

    /** The same of the phones that this one remembers: that there is none, or why they cannot be read. */
    @StringRes
    fun noPhones(held: Held): Int? = unread(held) ?: R.string.second_phones_none.takeIf { (held as? Held.Phones)?.phones.isNullOrEmpty() }

    /** The page of a phone that can recognise this one and asks again, [known] since a day or not, on [today]: what each of the two buttons does. */
    fun known(known: Recognisers.Known, today: LocalDate): List<SecondItem> {
        val since = known.since?.takeIf { it <= today }
        return listOf(
            if (since == null) SecondItem.Line(R.string.second_known_before) else SecondItem.Line(R.string.second_known_since, since.toString()),
            SecondItem.Line(R.string.second_known_go_on), SecondItem.Line(R.string.second_known_new), SecondItem.Line(R.string.second_known_nothing),
        )
    }

    /** What this phone has of the check, once it is over. */
    fun after(kept: Checked.Kept): SecondItem.Line = when (kept) {
        Checked.Kept.NOTHING -> SecondItem.Line(R.string.second_after)
        Checked.Kept.NEW_KEY -> SecondItem.Line(R.string.second_after_new, names = LIST)
        Checked.Kept.AS_BEFORE -> SecondItem.Line(R.string.second_after_known)
    }

    /** The list of the phones that can recognise this one, and the page on which its button stands. */
    private val LIST = listOf(R.string.second_list_title, R.string.second_be_checked)
}
