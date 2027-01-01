package org.visadahyu.datapavan.verifier

import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.safety.Stores
import java.time.LocalDate
import java.util.UUID

/** What a phone that wants to be recognised needs of the keystore besides ([FreshKeys]). */
interface LastingKeys : FreshKeys {
    /** Whether the phone says that an app may have attest keys of its own (Android 12 and later). It says so once for both places, so the chip may still refuse one. */
    val hasAttestKeys: Boolean

    /** Makes a lasting key under [alias] for its one [way], whose attestation carries [challenge]: in the secure [chip], or in the trusted environment. */
    fun makeLasting(alias: String, challenge: ByteArray, chip: Boolean, way: Way)

    /** [make], with the attestation signed by the attest key under [lasting], which has to be in the same place. [chain] then gives the one certificate. */
    fun makeUnder(lasting: String, alias: String, challenge: ByteArray, chip: Boolean, model: Boolean)

    /** The signature of the key under [alias] over [bytes], by ECDSA with SHA-256. */
    fun sign(alias: String, bytes: ByteArray): ByteArray

    /** The day on which the keystore has the key under [alias] as made; null where it does not say. */
    fun madeOn(alias: String): LocalDate?
}

/** What the pages of the phone that is checked ask for, so that they are tested without a keystore ([Recognisers]). Each blocks, and may fail as a keystore does. */
internal interface Answers {
    /** An answer for now only, of which nothing is kept. */
    fun forNowOnly(question: Question): Answered
    fun known(pair: String): Recognisers.Whether

    /** [shows] is given the answer once it is there, and says whether anybody will see it: only then does the key that there was go, and else the new one. */
    fun first(question: Question, yes: Yes, shows: (Answered.Answer) -> Boolean = { true }): Answered
    fun later(question: Question): Answered
    fun pairs(): List<String>?
    fun forget(pair: String): Boolean
    fun forgetAll(): Boolean
}

/**
 * The checked phone's side of a check by a phone that recognises it (ADR 0071, decision 5): one lasting key for each pair of phones, and its answers. **The keys are all that is kept:** what
 * is known of one, its pair, its way and its place, stands in its alias, and the day on which it was made is the keystore's own. No file, no name and no list of checks.
 *
 * A lasting key is made by [first] alone, after a [Yes] of this phone's user, and never under "Keep nothing on this phone": there every answer is for now only, whatever is asked for
 * here. An attest key is tried before a signing key, since the hardware itself then ties each fresh key to it, and since by Android's source later answers need no certificate of Google's;
 * for each the secure chip first, then the trusted environment. Every call blocks, for seconds where keys are made: never on the main thread.
 */
internal class Recognisers(
    private val keys: LastingKeys,
    private val edition: AnswerEdition,
    /** The Android version (`Build.VERSION.SDK_INT`). */
    private val sdk: Int,
    /** The setting "Keep nothing on this phone" ([org.visadahyu.datapavan.safety.Profile.on]). */
    private val keepsNothing: () -> Boolean,
    /** What a failure of the keystore means (`HardwareCheck.failureOf`). */
    private val failure: (Exception) -> IntegrityFailure,
) : Answers {
    /** A lasting key, as its alias tells it. Where a pair has two, the lower [turn] is the one that holds ([keysOf]). */
    private class Lasting(val alias: String, val way: Way, val chip: Boolean, val pair: String, val turn: Int)

    /** Whether a phone can recognise this one. */
    sealed interface Whether {
        data object No : Whether

        /** The keystore does not say. Never taken for a no: this phone would answer as a new one, which the other tells as a serious warning, and nobody would have chosen it. */
        data object NotTold : Whether
    }

    /**
     * A phone that can recognise this one asks again: this one's user is told so first, with the day on which it was let, and may have this phone answer as a new one. [since] is null
     * where that day is not sure.
     */
    data class Known(val since: LocalDate?) : Whether

    override fun forNowOnly(question: Question): Answered = Answering(keys, edition, sdk, failure).forNowOnly(question)

    /** Whether a phone with this [pair] can recognise this one. Under "Keep nothing on this phone" none can, whatever the keystore says or does not say. */
    override fun known(pair: String): Whether = synchronized(Answering.LOCK) {
        if (keepsNothing()) return Whether.No
        val keys = keysOf(pair) ?: return Whether.NotTold
        keys.holding()?.let { Known(since(it)) } ?: Whether.No
    }

    /**
     * The day of [lasting], but not of a signing key on Android 12 and later. It may be from Android 10 or 11, where there is no other kind, and the update to 12 gives each key that it
     * finds the day of its own move to the new keystore. The owner weighs by this day whether they know who asks.
     */
    private fun since(lasting: Lasting): LocalDate? = if (lasting.way == Way.SIGNS && sdk >= ANDROID_12) null else told { keys.madeOn(lasting.alias) }

    /** The pairs of the phones that can recognise this one, in the order of their digits, which tells nothing of when; null where the keystore does not say. */
    override fun pairs(): List<String>? = synchronized(Answering.LOCK) { lasting()?.map { it.pair }?.distinct()?.sorted() }

    /**
     * The first answer to [question] of a phone that wants to be recognised: a lasting key for the question's pair, in the place of one that there is ("Answer as a new phone"), and a
     * fresh one that it vouches for. Without a [yes] that holds, and under "Keep nothing on this phone", it is an answer for now only. Once the yes holds no more no further key is
     * made and there is no answer: whoever forgets everything waits for the one that is being made, and not for all that could follow. And whoever goes back before the answer is shown has
     * changed nothing: the key that there was goes after that alone, and the new one goes where nobody will see the answer.
     */
    override fun first(question: Question, yes: Yes, shows: (Answered.Answer) -> Boolean): Answered = synchronized(Answering.LOCK) {
        if (!yes.use() || keepsNothing()) return forNowOnly(question)
        sweep()
        val before = keysOf(question.pair) ?: return Answered.NotMade(IntegrityFailure.FAILED)
        val turn = (before.maxOfOrNull { it.turn } ?: 0) + 1
        var why = IntegrityFailure.FAILED
        val places = (if (keys.hasChip) listOf(true, false) else listOf(false)).toMutableList()
        for (way in if (keys.hasAttestKeys && sdk >= ANDROID_12) listOf(Way.ATTESTS, Way.SIGNS) else listOf(Way.SIGNS)) {
            for (chip in places.toList()) {
                if (!yes.holds) return Answered.NotMade(IntegrityFailure.FAILED)
                val lasting = Lasting("$PREFIX-${way.letter}${if (chip) 'c' else 't'}-${question.pair}-$turn", way, chip, question.pair, turn)
                var answer: ByteArray? = null
                try {
                    keys.makeLasting(lasting.alias, question.challenge(Question.Role.LASTING), chip, way)
                    val made = answer(question, lasting, Answering.withoutRoot(keys.chain(lasting.alias)), yes)
                    // The key of an answer that is given now would be gone a moment later.
                    goesOn(yes)
                    answer = made
                } catch (error: Exception) {
                    val failed = failure(error)
                    if (failed != IntegrityFailure.FAILED) {
                        // Google gave this place no certificates, whatever the key is for.
                        why = failed
                        places -= chip
                    }
                } finally {
                    if (answer == null) delete(lasting.alias)
                }
                if (answer != null) {
                    val given = Answered.Answer(answer, isTied = true)
                    var isShown = false
                    try {
                        isShown = shows(given)
                    } finally {
                        if (!isShown) delete(lasting.alias)
                    }
                    if (!isShown) return Answered.NotMade(IntegrityFailure.FAILED)
                    // The other phone is to know this one by the new key alone.
                    before.forEach { delete(it.alias) }
                    return given
                }
            }
        }
        Answered.NotMade(why)
    }

    /** A later answer to [question]: a fresh key that the lasting one of the question's pair vouches for. Nothing new is kept of it. */
    override fun later(question: Question): Answered = synchronized(Answering.LOCK) {
        val lasting = (if (keepsNothing()) null else holding(question.pair)) ?: return Answered.NotAsKnown
        sweep()
        try {
            answer(question, lasting, null, null)?.let { Answered.Answer(it, isTied = true) } ?: Answered.NotAsKnown
        } catch (error: Exception) {
            // Google's certificates are wanting, which a lasting key that signs needs each time; anything else is the lasting key's.
            failure(error).let { if (it == IntegrityFailure.FAILED) Answered.NotAsKnown else Answered.NotMade(it) }
        }
    }

    /** Before each fresh key of a first answer, and before it is given: throws once its [yes] holds no more. A later answer has none. */
    private fun goesOn(yes: Yes?) = check(yes?.holds != false) { "everything was forgotten meanwhile" }

    /** The answer with a fresh key under [lasting], and with that one's [certificates] and its [yes] in a first answer; null where its certificates make none. */
    private fun answer(question: Question, lasting: Lasting, certificates: List<ByteArray>?, yes: Yes?): ByteArray? {
        goesOn(yes)
        val fresh = try {
            // The model, where the phone confirms it: in an attestation of an attest key too, though no phone has shown that yet.
            if (sdk >= ANDROID_12) fresh(question, lasting, model = true) else fresh(question, lasting, model = false)
        } catch (error: Exception) {
            if (sdk < ANDROID_12 || failure(error) != IntegrityFailure.FAILED) throw error
            goesOn(yes)
            fresh(question, lasting, model = false)
        }
        return Answering.packed(AnswerInside.write(edition, lasting.way, fresh, certificates) { keys.sign(lasting.alias, question.signed(it)) })
    }

    /** The certificates of a fresh key, which is deleted once they are read, as every answer's is. */
    private fun fresh(question: Question, lasting: Lasting, model: Boolean): List<ByteArray> {
        val alias = "${Answering.ALIAS_PREFIX}-${UUID.randomUUID()}"
        val challenge = question.challenge(Question.Role.FRESH)
        try {
            return if (lasting.way == Way.ATTESTS) {
                keys.makeUnder(lasting.alias, alias, challenge, lasting.chip, model)
                // The one that the lasting key signed, and not those above it, should a keystore give them too. Nothing is looked for in its names: by Android's they look as a root's.
                keys.chain(alias).take(1).map { it.encoded }
            } else {
                keys.make(alias, challenge, lasting.chip, model)
                Answering.withoutRoot(keys.chain(alias))
            }
        } finally {
            delete(alias)
        }
    }

    /** "Forget" for the phone of [pair]: it cannot recognise this one any more. Whether no key of it is left. */
    override fun forget(pair: String): Boolean = forget { it.pair == pair }

    /** The same for all of them; a yes from before holds no more. */
    override fun forgetAll(): Boolean {
        Yes.endAll()
        return forget { true }
    }

    private fun forget(which: (Lasting) -> Boolean): Boolean = synchronized(Answering.LOCK) {
        lasting().orEmpty().filter(which).forEach { delete(it.alias) }
        lasting()?.none(which) == true
    }

    /**
     * Deletes what a killed process left: fresh keys ([Answering.sweep]), and a second lasting key of a pair, which was made for an answer that nobody read, since the one before it goes
     * as soon as the answer is shown.
     */
    fun sweep() = synchronized(Answering.LOCK) {
        Answering(keys, edition, sdk, failure).sweep()
        lasting().orEmpty().groupBy { it.pair }.values.forEach { ofPair -> ofPair.sortedBy { it.turn }.drop(1).forEach { delete(it.alias) } }
    }

    private fun holding(pair: String): Lasting? = keysOf(pair)?.holding()

    private fun List<Lasting>.holding(): Lasting? = minByOrNull { it.turn }

    private fun keysOf(pair: String): List<Lasting>? = lasting()?.filter { it.pair == pair }

    /** Every lasting key that the keystore holds, or null where it does not say. */
    private fun lasting(): List<Lasting>? = told { keys.aliases() }?.mapNotNull { alias ->
        FORM.matchEntire(alias)?.destructured?.let { (way, place, pair, turn) -> Lasting(alias, Way.entries.first { it.letter == way.single() }, place == "c", pair, turn.toInt()) }
    }

    private fun <T> told(ask: () -> T): T? = try {
        ask()
    } catch (_: Exception) {
        null
    }

    private fun delete(alias: String) {
        told { keys.delete(alias) }
    }

    private companion object {
        const val PREFIX = Stores.LASTING_KEY_PREFIX

        /** API 31, as [Answering] has it. */
        const val ANDROID_12 = 31

        val Way.letter: Char get() = if (this == Way.ATTESTS) 'a' else 's'

        /** The way, the place (the chip or the trusted environment), the pair, and which one of the pair's it is. */
        val FORM = Regex("${Regex.escape(PREFIX)}-([as])([ct])-([0-9]{5})-([0-9]{1,6})")
    }
}
