package org.visadahyu.datapavan.verifier

import android.content.Context
import org.visadahyu.datapavan.audit.SessionMemory
import org.visadahyu.datapavan.safety.Profile
import java.time.LocalDate

/** What a place holds of the phones that are remembered. */
internal sealed interface Held {
    data class Phones(val phones: List<RememberedPhone>) : Held

    /** It cannot be opened now, as on a locked phone or with a keystore that is busy: not known, and never the same as none. */
    data object Closed : Held

    /** It can never be opened again: its key is gone, or the file is damaged. That stays said until the user has all of it forgotten. */
    data object Lost : Held
}

/** Where the phones that are remembered are kept: sealed on the disk ([SealedPhones]), or under "Keep nothing on this phone" in memory. */
internal interface PhonesPlace {
    fun read(): Held

    /** Whether [phones] are there now, in the place of those before. */
    fun write(phones: List<RememberedPhone>): Boolean

    /** Whether nothing is there any more. */
    fun forget(): Boolean
}

/** In this process's memory alone, until the screen turns off (ADR 0047; [SessionMemory.clear]). */
internal object SessionPhones : PhonesPlace {
    override fun read(): Held = Held.Phones(SessionMemory.phones)

    override fun write(phones: List<RememberedPhone>): Boolean {
        SessionMemory.phones = phones
        return true
    }

    override fun forget(): Boolean = write(emptyList())
}

/**
 * The other phones that this one remembers (ADR 0071, decision 7), and what a check says beside them. **Nothing is written down without a [Yes],** but what a
 * check without a change makes newer of a phone that is remembered already. Every call may wait for the keystore: never on the main thread.
 */
internal class RememberedPhones(
    /** Where they are kept now: asked each time, since the setting "Keep nothing on this phone" may have changed. */
    private val place: () -> PhonesPlace,
    private val today: () -> LocalDate,
    /** Whether the lab has an unlocked test phone count as one that can be remembered, as every emulator is: a debug build alone may say so ([VerifierLab]). */
    private val unlockedCounts: () -> Boolean = { false },
) {
    constructor(context: Context) : this(
        { if (Profile.on(context)) SessionPhones else SealedPhones.of(context) }, LocalDate::now, { VerifierLab.unlockedCounts(context) },
    )

    /** What is remembered, in the order in which it was first. */
    fun held(): Held = synchronized(LOCK) { place().read() }

    /**
     * New digits for [phone], or for one that nothing is remembered of: then of a pair that no phone here has, so that none is taken for another. Null where what is remembered cannot
     * be read, since nobody knows then which pairs there are; the answer could not be held against it either ([WhyNot.MEMORY_CLOSED]).
     */
    fun ask(phone: RememberedPhone?): Asked? = pairFor(phone)?.let(Asked::ask)

    internal fun pairFor(phone: RememberedPhone?): String? {
        if (phone != null) return phone.pair
        val taken = (held() as? Held.Phones ?: return null).phones.map { it.pair }.toSet()
        return generateSequence { Question.ask().pair }.first { it !in taken }
    }

    /**
     * What [result], of a question with the digits of [pair], says beside [before]: what [held] gave for that pair before the check, whose lasting key the
     * check was given. Where nothing changed but what an update makes newer, that is remembered here and now, as the ordinary case; whether it is, is told ([Told.NoChange.isWritten]).
     */
    fun told(pair: String, before: RememberedPhone?, result: CheckResult): Told = when (val told = Told.of(pair, before, result, ::mayRemember)) {
        is Told.NoChange -> told.copy(isWritten = broughtUpToDate(told))
        else -> told
    }

    private fun broughtUpToDate(told: Told.NoChange): Boolean = synchronized(LOCK) {
        val place = place()
        val phones = (place.read() as? Held.Phones)?.phones.orEmpty()
        // Gone or another since the check began: then there is nothing to bring up to date.
        told.phone in phones && place.write(phones.map { if (it == told.phone) it.copy(state = PhoneState(told.facts), last = maxOf(it.last, today())) else it })
    }

    private fun mayRemember(facts: CheckResult.Facts): MayRemember = when {
        facts.tied == null -> MayRemember.NO_LASTING_KEY
        !PhoneState(facts).isVouchedFor && !(facts.test && unlockedCounts()) -> MayRemember.NOT_VOUCHED_FOR
        else -> MayRemember.YES
    }

    /** What became of a yes. */
    enum class Remembering {
        DONE,

        /** What was answered may not be remembered ([MayRemember]), or the yes holds no more or was used. */
        REFUSED,

        /** As many are remembered as there is room for ([MOST]). */
        FULL,

        /** It could not be written, or what is remembered is another than when the check was made. What was there still is, unless the disk itself failed in the writing. */
        FAILED,
    }

    /**
     * "Remember that phone", under the name [name] if the user gives one, and after a change "Remember this from now on": [told]'s values stand in the place of
     * those before, and its days begin anew, since both are days of those values. The phone keeps its number, and its name too where no [name] is given; an empty one takes it away.
     */
    fun remember(told: Told, yes: Yes, name: String? = null): Remembering {
        val (before, facts) = when (told) {
            is Told.First -> null to told.facts
            is Told.Changed -> told.phone to told.facts
            is Told.NotRecognised -> told.phone to (told.facts ?: return Remembering.REFUSED)
            is Told.NoChange, is Told.NotMade -> return Remembering.REFUSED
        }
        // Asked again here, whatever a page made of it.
        if (mayRemember(facts) != MayRemember.YES) return Remembering.REFUSED
        val key = (facts.tied as? CheckResult.Tied.New)?.key ?: before?.key ?: return Remembering.REFUSED
        val pair = before?.pair ?: (told as Told.First).pair
        return synchronized(LOCK) {
            if (!yes.use()) return Remembering.REFUSED
            val place = place()
            val phones = (place.read() as? Held.Phones)?.phones ?: return Remembering.FAILED
            val now = phones.firstOrNull { it.pair == pair }
            // A clock that lost its time gives a day of years ago, and the next result would name that. It is no day before that of the list which the answer was held against.
            val day = maxOf(today(), facts.withdrawnKeysOf ?: LocalDate.MIN)
            val next = RememberedPhone(
                pair, before?.number ?: generateSequence(1) { it + 1 }.first { number -> phones.none { it.number == number } }, if (name == null) before?.name else named(name), key,
                PhoneState(facts), day, day,
            )
            when {
                now != before -> if (now != null && now.key == key && now.state == next.state) Remembering.DONE else Remembering.FAILED
                before == null && phones.size >= MOST -> Remembering.FULL
                place.write(if (before == null) phones + next else phones.map { if (it == before) next else it }) -> Remembering.DONE
                else -> Remembering.FAILED
            }
        }
    }

    /** Calls the phone of [pair] [name], or by its number again where that is empty; whether it is so now. */
    fun rename(pair: String, name: String): Boolean = change { phones -> phones.map { if (it.pair == pair) it.copy(name = named(name)) else it } }

    /** Forgets the phone of [pair]; whether it is gone. */
    fun forget(pair: String): Boolean = change { phones -> phones.filter { it.pair != pair } }

    /** Forgets all of them, also where they cannot be opened; whether they are gone. */
    fun forgetAll(): Boolean = forgetIn(place())

    private fun change(change: (List<RememberedPhone>) -> List<RememberedPhone>): Boolean = synchronized(LOCK) {
        val place = place()
        // Over what cannot be read nothing is written: it would replace what may be read again.
        val phones = (place.read() as? Held.Phones)?.phones ?: return false
        val next = change(phones)
        if (next.isEmpty()) place.forget() else next == phones || place.write(next)
    }

    companion object {
        /** More than these are not remembered: a list that nobody reads through is of no use, and each check opens all of it. */
        const val MOST = 50

        /** The longest name, in characters. */
        const val LONGEST_NAME = 40

        /** One change at a time in the process, and none of them after everything was forgotten. */
        private val LOCK = Any()

        /** [name] as it is kept: one line of bounded length, without signs that nobody sees and that could turn the text around it; null where nothing is left. */
        fun named(name: String): String? = name.map { if (it.isWhitespace()) ' ' else it }
            .filterNot { it.isISOControl() || it.category == CharCategory.FORMAT && it != '\u200c' && it != '\u200d' || it.category == CharCategory.LINE_SEPARATOR }
            .joinToString("").trim().take(LONGEST_NAME).trim().dropLastWhile { it.isHighSurrogate() }.ifEmpty { null }

        /** Empties [place], after which no yes from before is heard any more. */
        fun forgetIn(place: PhonesPlace): Boolean {
            Yes.endAll()
            return synchronized(LOCK) { place.forget() }
        }
    }
}
