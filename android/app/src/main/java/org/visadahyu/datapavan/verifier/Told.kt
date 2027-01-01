package org.visadahyu.datapavan.verifier

import java.time.LocalDate

/** What another phone's hardware said at a check, as far as the next one is held against it (ADR 0071, decision 6, "In a later answer"). */
internal data class PhoneState(
    /** The app that answered. Which of its genuine signers Android named is not remembered: an update of Android may name another (`AnswerCheck` takes each). */
    val edition: AnswerEdition,
    val chip: Boolean,
    val deviceLocked: Boolean,
    val verifiedBoot: Int,
    val bootKey: String,
    val bootHash: String?,
    val osVersion: Int?,
    val osPatchLevel: Int?,
    val vendorPatchLevel: Int?,
    val bootPatchLevel: Int?,
    val model: CheckResult.Model?,
) {
    constructor(facts: CheckResult.Facts) : this(
        facts.edition, facts.chip, facts.deviceLocked, facts.verifiedBoot, facts.bootKey, facts.bootHash, facts.osVersion, facts.osPatchLevel, facts.vendorPatchLevel,
        facts.bootPatchLevel, facts.model,
    )

    /**
     * Whether a system that the hardware verified runs on a locked phone. Any other can say what it likes, so that "no change" would mean nothing: such a
     * phone is shown and never remembered (decision 7).
     */
    val isVouchedFor: Boolean get() = deviceLocked && verifiedBoot in 0..1
}

/** Another phone as this one remembers it, after a yes, and nothing else of it (ADR 0071, decision 7): no check but the first and the last, and of these the days alone. */
internal data class RememberedPhone(
    /** The five digits by which it finds its lasting key for this phone. */
    val pair: String,
    /** "Phone 1", where it has no name: its own for as long as it is remembered. */
    val number: Int,
    /** What the user calls it. */
    val name: String?,
    val key: LastingKey,
    val state: PhoneState,
    /**
     * The day on which a yes made what was said the ground of each comparison: of the first check, or of the last "Remember this from now on". Never one before the list that was held
     * against it. **It is no day since which nothing changed:** a check that found a change, or did not recognise the phone, is written down nowhere until the user accepts it.
     */
    val first: LocalDate,
    /** The day of the check that [state] is of: of that yes, or of the last check since that differed by updates alone. The next one is held against it. */
    val last: LocalDate,
)

/** What may be another at a later check, in the order in which it is told: how the system was started before all else. */
internal enum class Value {
    LOCK_STATE, BOOT_STATE, BOOT_KEY,

    /** Whether a secure chip answered or the trusted environment, and which edition of Datapavan: with either another, the phone is not recognised. A new key can come with both, unseen. */
    CHIP, EDITION,
    MODEL, ANDROID, SYSTEM_PATCH, VENDOR_PATCH, BOOT_PATCH, BOOT_HASH,
}

/** How a value differs from the one that is remembered. */
internal enum class How {
    OTHER,
    OLDER,

    /** The hardware said it before, and now it does not: that is no sign that it stayed the same. */
    NOT_TOLD,
}

/** One difference, each a value of its own. */
internal data class Change(val value: Value, val how: How)

/** What differs between two checks: [changes], and apart from them what an update brings, [newer], which is the ordinary case. */
internal data class Differences(val changes: List<Change>, val newer: List<Value>) {
    companion object {
        /**
         * What differs in [now] from [before]. What is digests of the system itself changes with each update, so it is told only where the version and the
         * three patch levels all stayed the same. Of what the hardware did not say before, its saying it now is an update's too.
         */
        fun of(before: PhoneState, now: PhoneState): Differences {
            val changes = mutableListOf<Change>()
            val newer = mutableListOf<Value>()
            fun <T> held(value: Value, was: T?, isNow: T?, how: (T, T) -> How?) {
                if (was == isNow) return
                val different = if (was == null) null else if (isNow == null) How.NOT_TOLD else how(was, isNow)
                if (different == null) newer += value else changes += Change(value, different)
            }
            fun <T> other(value: Value, was: T?, isNow: T?) = held(value, was, isNow) { _, _ -> How.OTHER }
            fun version(value: Value, was: Int?, isNow: Int?) = held(value, was, isNow) { old, new -> How.OLDER.takeIf { new < old } }

            other(Value.LOCK_STATE, before.deviceLocked, now.deviceLocked)
            other(Value.BOOT_STATE, before.verifiedBoot, now.verifiedBoot)
            other(Value.BOOT_KEY, before.bootKey, now.bootKey)
            other(Value.CHIP, before.chip, now.chip)
            other(Value.EDITION, before.edition, now.edition)
            other(Value.MODEL, before.model, now.model)
            val versions = listOf(PhoneState::osVersion, PhoneState::osPatchLevel, PhoneState::vendorPatchLevel, PhoneState::bootPatchLevel)
            listOf(Value.ANDROID, Value.SYSTEM_PATCH, Value.VENDOR_PATCH, Value.BOOT_PATCH).zip(versions).forEach { (value, of) -> version(value, of(before), of(now)) }
            if (versions.all { it(before) == it(now) }) other(Value.BOOT_HASH, before.bootHash, now.bootHash)
            return Differences(changes, newer)
        }
    }
}

/** Whether what an answer said can be remembered, after a yes. */
internal enum class MayRemember {
    YES,

    /** It was for now only: there is nothing to know that phone by. */
    NO_LASTING_KEY,

    /** Its bootloader is unlocked, or its system is not verified ([PhoneState.isVouchedFor]). */
    NOT_VOUCHED_FOR,
}

/** In what an answer was not that of the phone that is remembered. */
internal enum class Unrecognised {
    /** It was for now only, as every phone answers until its owner chooses otherwise, and as one that forgot its lasting key. */
    FOR_NOW_ONLY,

    /** It brought a new lasting key. Android ends the old one where the state of the start changes, so this is mostly seen with such a change. */
    NEW_KEY,

    /** Another lasting key than the one that is remembered vouched for it. */
    ANOTHER_KEY,

    /** The key is the one that is remembered, and another part of the hardware answered, or another edition of Datapavan. */
    OTHER_HARDWARE,
    OTHER_APP,
}

/**
 * What a check came to beside what this phone remembers (ADR 0071, decisions 6, 7 and 9), for whoever finds the words: each of these has its own. A check that could
 * not be made is none of the others, and above all not [NoChange].
 */
internal sealed interface Told {
    /** The name of the remembered phone that the offer under this result would change, and which stays with it: null where it has none, or nothing is offered for a phone from before. */
    val nameBefore: String?
        get() = when (this) {
            is Changed -> phone.name
            is NotRecognised -> phone.name
            is NoChange, is First, is NotMade -> null
        }

    /** Nothing is known of a change, neither that there is one nor that there is none. */
    data class NotMade(val result: CheckResult.NotMade) : Told

    /** Nothing was remembered for the question's [pair], so there is nothing to compare with yet. */
    data class First(val pair: String, val facts: CheckResult.Facts, val mayRemember: MayRemember) : Told

    /**
     * The same key answered, and nothing is another than in [phone], as it was remembered until now, but what an update makes [newer]. [isWritten] says whether that and this day are
     * remembered now. Where they are not, the next check is held against what was there before: a phone that went back to an older system meanwhile would be told as one without a change.
     */
    data class NoChange(val phone: RememberedPhone, val facts: CheckResult.Facts, val newer: List<Value>, val isWritten: Boolean) : Told

    /** The same key answered, and something changed. [phone] stays as it is remembered until the user says "Remember this from now on". */
    data class Changed(val phone: RememberedPhone, val facts: CheckResult.Facts, val differences: Differences, val mayRemember: MayRemember) : Told

    /**
     * That phone did not answer as [phone], the one that is remembered. What its hardware says stands for itself, as at a first check, where it could be
     * checked at all; the differences are between it and what is remembered, and may be those between two phones.
     */
    data class NotRecognised(val phone: RememberedPhone, val why: Unrecognised, val facts: CheckResult.Facts?, val differences: Differences?, val mayRemember: MayRemember) : Told

    companion object {
        /** What [result] of a question with the digits of [pair] says beside [before], which is what is remembered for them, or null where nothing is. It writes nothing ([NoChange.isWritten]). */
        fun of(pair: String, before: RememberedPhone?, result: CheckResult, mayRemember: (CheckResult.Facts) -> MayRemember): Told = when (result) {
            is CheckResult.NotMade ->
                if (before == null || result.why != WhyNot.ANOTHER_KEY) NotMade(result) else NotRecognised(before, Unrecognised.ANOTHER_KEY, null, null, MayRemember.NO_LASTING_KEY)
            is CheckResult.Facts -> if (before == null) First(pair, result, mayRemember(result)) else beside(before, result, mayRemember(result))
        }

        private fun beside(before: RememberedPhone, facts: CheckResult.Facts, mayRemember: MayRemember): Told {
            val differences = Differences.of(before.state, PhoneState(facts)).let {
                // The two kinds of answer try the chip and the trusted environment in orders of their own ([Answering], [Recognisers]): a sound phone may answer for now only from another
                // place than its lasting key's, and that would be told with a cause that is none.
                if (facts.tied == null) it.copy(changes = it.changes.filterNot { change -> change.value == Value.CHIP }) else it
            }
            val why = when {
                facts.tied == null -> Unrecognised.FOR_NOW_ONLY
                facts.tied is CheckResult.Tied.New -> Unrecognised.NEW_KEY
                facts.chip != before.state.chip -> Unrecognised.OTHER_HARDWARE
                facts.edition != before.state.edition -> Unrecognised.OTHER_APP
                else -> null
            }
            return when {
                why != null -> NotRecognised(before, why, facts, differences, mayRemember)
                differences.changes.isNotEmpty() -> Changed(before, facts, differences, mayRemember)
                else -> NoChange(before, facts, differences.newer, isWritten = false)
            }
        }
    }
}
