package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.AppSigners
import org.visadahyu.datapavan.audit.AttestationChain
import org.visadahyu.datapavan.audit.IntegrityFailure
import java.io.File
import java.security.KeyPair
import java.security.Signature
import java.security.cert.X509Certificate
import java.time.LocalDate

/**
 * A keystore over the hardware of [phone], which makes what it is asked for: lasting keys and fresh ones, each with a statement of the engine's table ([MadeStatements]) for its
 * challenge, purpose and place, and with the model only where that was asked for. [refuses] says what it does not make, and [meanwhile] what happens while it makes a key: a real one takes seconds.
 */
internal class MadeKeystore(private val phone: MadeCertificates.Phone, override val hasChip: Boolean = false, override val hasAttestKeys: Boolean = true) : LastingKeys {
    /** What was asked for: a lasting key by its way, or a fresh one, with the model or not; in the chip or not. */
    data class Asked(val way: Way?, val chip: Boolean, val model: Boolean = false, val under: Boolean = false)

    private class Key(val keys: KeyPair, val chain: List<X509Certificate>, val asked: Asked, var day: LocalDate)

    private val held = linkedMapOf<String, Key>()
    val made = mutableListOf<Asked>()
    var refuses: (Asked) -> Exception? = { null }
    var silent = false

    /** The day on which a key is made from now on; each keeps its own. */
    var day: LocalDate = LocalDate.of(2026, 12, 12)
    var onSign: () -> Unit = {}
    var meanwhile: () -> Unit = {}

    private fun statement(challenge: ByteArray, asked: Asked): Statement {
        val whole = Statement(challenge, level = if (asked.chip) 2 else 1).withHardware(Statement.purpose(if (asked.way == Way.ATTESTS) 7 else 2))
        val wanted = if (asked.model) whole else MadeStatements.withoutModel(whole)
        return MadeStatements.ALL.values.first { it.extension().contentEquals(wanted.extension()) }
    }

    private fun make(alias: String, asked: Asked, chain: (KeyPair) -> List<X509Certificate>) {
        made += asked
        meanwhile()
        refuses(asked)?.let { throw it }
        val keys = MadeCertificates.newKeys()
        held[alias] = Key(keys, chain(keys), asked, day)
    }

    override fun make(alias: String, challenge: ByteArray, chip: Boolean, model: Boolean) {
        val asked = Asked(null, chip, model)
        make(alias, asked) { phone.attest(statement(challenge, asked), it) }
    }

    override fun makeLasting(alias: String, challenge: ByteArray, chip: Boolean, way: Way) {
        val asked = Asked(way, chip)
        make(alias, asked) { phone.attest(statement(challenge, asked), it) }
    }

    /** As Android has it: the one certificate, signed by the attest key, whose issuer and subject bear the same name. */
    override fun makeUnder(lasting: String, alias: String, challenge: ByteArray, chip: Boolean, model: Boolean) {
        val above = held.getValue(lasting)
        check(above.asked.way == Way.ATTESTS && above.asked.chip == chip)
        val asked = Asked(null, chip, model, under = true)
        make(alias, asked) { listOf(MadeCertificates.leaf(statement(challenge, asked).extension(), it, Authority(above.chain[0].subjectX500Principal.encoded, above.keys, above.chain[0]))) }
    }

    override fun sign(alias: String, bytes: ByteArray): ByteArray {
        onSign()
        val key = held.getValue(alias)
        check(key.asked.way == Way.SIGNS)
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(key.keys.private)
            update(bytes)
            sign()
        }
    }

    override fun madeOn(alias: String): LocalDate? = held[alias]?.day

    /** The update from Android 11 to 12: every key goes to the new keystore, which writes down the day of that. */
    fun movesOn(day: LocalDate) = held.values.forEach { it.day = day }
    override fun chain(alias: String): List<X509Certificate> = held.getValue(alias).chain
    override fun aliases(): List<String> = if (silent) throw IllegalStateException("keystore") else held.keys.toList()
    override fun delete(alias: String) {
        held.remove(alias)
    }

    /** Leaves a key under [alias], as a killed process or another part of the app would. */
    fun leave(alias: String) {
        held[alias] = Key(MadeCertificates.newKeys(), emptyList(), Asked(null, false), day)
    }
}

/** The checked phone's lasting keys: made after a yes alone, one for a pair, and gone when they are forgotten; and the answers with them, which the check of the other phone reads. */
class RecognisersTest {
    private val google = MadeCertificates.root()
    private val phone = MadeCertificates.factoryPhone(google)
    private val question = MadeStatements.QUESTION
    private val later = MadeStatements.OTHER_QUESTION
    private val signers = File("../../data/app-signers").let { AppSigners.parse(File(it, "apps.tsv").readText(), File(it, "signers.tsv").readText()) }
    private val checker = AnswerCheck({ AttestationChain(listOf(google.certificate), emptySet()) }, { signers }, EngineStandIn::readAnswer, MadeStatements::parse, { MadeCertificates.TODAY }, false)

    private class NoKeys : Exception()

    private var keepsNothing = false
    private fun recognisers(keys: MadeKeystore, sdk: Int = 36) =
        Recognisers(keys, AnswerEdition.BASIC, sdk, { keepsNothing }) { if (it is NoKeys) IntegrityFailure.KEYS_UNAVAILABLE else IntegrityFailure.FAILED }

    private fun facts(answered: Answered, question: Question, known: LastingKey? = null): CheckResult.Facts =
        checker.check(question, (answered as Answered.Answer).bytes, recognises = true, known = known).let { it as? CheckResult.Facts ?: throw AssertionError("$it") }

    private fun key(answered: Answered, question: Question = this.question) = (facts(answered, question).tied as CheckResult.Tied.New).key
    private fun MadeKeystore.lasting() = aliases().filter { it.startsWith("datapavan-recognised-") }

    private val both = question.pair.also { assertEquals(it, later.pair) }

    /** The whole of it, in each way and each place: what the one phone makes, the other knows again, and nothing but the lasting key stays. */
    @Test
    fun `a phone that said yes is recognised at the next check`() {
        for ((way, chip) in listOf(Way.ATTESTS to true, Way.ATTESTS to false, Way.SIGNS to true, Way.SIGNS to false)) {
            val keys = MadeKeystore(phone, hasChip = chip, hasAttestKeys = way == Way.ATTESTS)
            val recognisers = recognisers(keys)
            assertEquals(Recognisers.Whether.No, recognisers.known(both))
            assertEquals(Answered.NotAsKnown, recognisers.later(question))
            val known = key(recognisers.first(question, Yes.given()))
            assertEquals(way, known.way)
            assertEquals("the lasting key alone stays", listOf("datapavan-recognised-${if (way == Way.ATTESTS) "a" else "s"}${if (chip) "c" else "t"}-12345-1"), keys.aliases())
            assertEquals(Recognisers.Known(keys.day.takeIf { way == Way.ATTESTS }), recognisers.known(both))
            val again = facts(recognisers.later(later), later, known)
            assertEquals(CheckResult.Tied.Known to chip, again.tied to again.chip)
            assertEquals("Pixel 9 Pro", again.model?.name)
            assertEquals(1, keys.aliases().size)
        }
    }

    /** The owner weighs by the day whether they know who asks: a wrong one is worse than none. */
    @Test
    fun `the day is the one on which the key was made, or none`() {
        val (made, later) = LocalDate.of(2026, 3, 12) to LocalDate.of(2026, 11, 1)
        for (hasAttestKeys in listOf(true, false)) {
            val sdk = if (hasAttestKeys) 31 else 30
            val keys = MadeKeystore(phone, hasAttestKeys = hasAttestKeys).apply { day = made }
            recognisers(keys, sdk).first(question, Yes.given())
            keys.day = later
            assertEquals(Recognisers.Known(made), recognisers(keys, sdk).known(both))
        }
        // A signing key from Android 11, once the phone has 12: the keystore gives the day of the update.
        val keys = MadeKeystore(phone).apply { day = made }
        recognisers(keys, sdk = 30).first(question, Yes.given())
        keys.movesOn(later)
        assertEquals(Recognisers.Known(null), recognisers(keys, sdk = 31).known(both))
    }

    /** A wipe waits for the answer that is being made: for the one key, and not for the dozen that an old phone could still try. */
    @Test
    fun `no further key is made once everything was forgotten, and no answer is given`() {
        for (refuses in listOf(true, false)) {
            fun keystore() = MadeKeystore(phone, hasChip = true).apply { if (refuses) this.refuses = { asked -> IllegalStateException("keystore").takeIf { asked.way == null } } }
            val all = keystore().also { recognisers(it).first(question, Yes.given()) }.made.size
            assertEquals(if (refuses) 12 else 2, all)
            for (last in 1..all) {
                val keys = keystore()
                keys.meanwhile = { if (keys.made.size == last) Yes.endAll() }
                assertEquals(Answered.NotMade(IntegrityFailure.FAILED), recognisers(keys).first(question, Yes.given()))
                assertEquals(last, keys.made.size)
                assertEquals(emptyList<String>(), keys.aliases())
            }
        }
    }

    @Test
    fun `no lasting key is made without a yes that holds, nor under the setting that keeps nothing`() {
        val keys = MadeKeystore(phone)
        fun forNow(answered: Answered) = assertNull(facts(answered, question).tied).also { assertEquals(emptyList<String>(), keys.aliases()) }
        forNow(Answering(keys, AnswerEdition.BASIC, 36) { IntegrityFailure.FAILED }.forNowOnly(question))
        assertEquals(Answered.NotAsKnown, recognisers(keys).later(question))
        // Everything was forgotten since the yes.
        val yes = Yes.given()
        assertTrue(recognisers(keys).forgetAll())
        forNow(recognisers(keys).first(question, yes))
        keepsNothing = true
        forNow(recognisers(keys).first(question, Yes.given()))
        assertTrue(keys.made.none { it.way != null })
        // And what is there from before is not used, nor told.
        keepsNothing = false
        recognisers(keys).first(question, Yes.given())
        keepsNothing = true
        assertEquals(Recognisers.Whether.No, recognisers(keys).known(both))
        keys.silent = true
        assertEquals("nor is the keystore asked", Recognisers.Whether.No, recognisers(keys).known(both))
        keys.silent = false
        assertEquals(Answered.NotAsKnown, recognisers(keys).later(later))
    }

    @Test
    fun `an attest key before a signing one, and the secure chip before the trusted environment`() {
        fun asked(keys: MadeKeystore, sdk: Int = 36): List<Pair<Way, Boolean>> {
            keys.refuses = { IllegalStateException("keystore") }
            assertEquals(Answered.NotMade(IntegrityFailure.FAILED), recognisers(keys, sdk).first(question, Yes.given()))
            assertEquals(emptyList<String>(), keys.aliases())
            return keys.made.map { requireNotNull(it.way) to it.chip }
        }
        val all = listOf(Way.ATTESTS to true, Way.ATTESTS to false, Way.SIGNS to true, Way.SIGNS to false)
        assertEquals(all, asked(MadeKeystore(phone, hasChip = true)))
        assertEquals(all.filter { !it.second }, asked(MadeKeystore(phone)))
        // Where the phone offers none, and before Android 12, whatever it says.
        assertEquals(all.drop(2), asked(MadeKeystore(phone, hasChip = true, hasAttestKeys = false)))
        assertEquals(all.drop(2), asked(MadeKeystore(phone, hasChip = true), sdk = 30))
        // The first that works is the one, and what was tried before it leaves nothing: here the lasting key of each other is made, and its fresh one refused.
        for ((way, chip) in all) {
            val keys = MadeKeystore(phone, hasChip = true)
            keys.refuses = { asked ->
                val at = all.indexOf((keys.made.last { it.way != null }.way) to asked.chip)
                IllegalStateException("keystore").takeIf { asked.way == null && at < all.indexOf(way to chip) }
            }
            assertEquals(way, key(recognisers(keys).first(question, Yes.given())).way)
            assertEquals(1, keys.aliases().size)
            assertEquals(chip, keys.made.last().chip)
        }
    }

    @Test
    fun `the model is asked for, and the key made without it where the phone does not offer it`() {
        for (hasAttestKeys in listOf(true, false)) {
            val keys = MadeKeystore(phone, hasAttestKeys = hasAttestKeys)
            keys.refuses = { asked -> IllegalStateException("keystore").takeIf { asked.model } }
            val recognisers = recognisers(keys)
            val known = key(recognisers.first(question, Yes.given()))
            facts(recognisers.later(later), later, known)
            val fresh = MadeKeystore.Asked(null, chip = false, model = true, under = hasAttestKeys)
            assertEquals(listOf(fresh, fresh.copy(model = false), fresh, fresh.copy(model = false)), keys.made.filter { it.way == null })
        }
        // Before Android 12 no model can be asked for.
        val keys = MadeKeystore(phone).also { recognisers(it, sdk = 30).first(question, Yes.given()) }
        assertEquals(listOf(false), keys.made.filter { it.way == null }.map { it.model })
    }

    /** The phone refuses the model at a later check, as after an update: the same key answers, and what is told no more is told as that. */
    @Test
    fun `a model that is not told any more is a change between two checks of one phone`() {
        for (hasAttestKeys in listOf(true, false)) {
            val keys = MadeKeystore(phone, hasAttestKeys = hasAttestKeys)
            val first = facts(recognisers(keys).first(question, Yes.given()), question)
            val day = LocalDate.of(2027, 1, 1)
            val known = RememberedPhone(both, 1, null, (first.tied as CheckResult.Tied.New).key, PhoneState(first), day, day)
            fun told() = Told.of(both, known, facts(recognisers(keys).later(later), later, known.key)) { MayRemember.YES }
            assertEquals(emptyList<Value>(), (told() as Told.NoChange).newer)
            keys.refuses = { asked -> IllegalStateException("keystore").takeIf { asked.model } }
            assertEquals(Differences(listOf(Change(Value.MODEL, How.NOT_TOLD)), emptyList()), (told() as Told.Changed).differences)
        }
    }

    /** What Google's certificates are wanting for is told, so that the phone is connected; the same place is not asked again. */
    @Test
    fun `a phone without certificates says so`() {
        val none = MadeKeystore(phone, hasChip = true).apply { refuses = { NoKeys() } }
        assertEquals(Answered.NotMade(IntegrityFailure.KEYS_UNAVAILABLE), recognisers(none).first(question, Yes.given()))
        assertEquals(listOf(Way.ATTESTS to true, Way.ATTESTS to false), none.made.map { it.way to it.chip })
        // At a later check a signing key needs them again for each fresh key, and an attest key does not.
        val signs = MadeKeystore(phone, hasAttestKeys = false).also { recognisers(it).first(question, Yes.given()) }
        signs.refuses = { NoKeys() }
        assertEquals(Answered.NotMade(IntegrityFailure.KEYS_UNAVAILABLE), recognisers(signs).later(later))
        // A lasting key that Android lets be used no more: that is for the user, who may answer as a new phone. It is not deleted for it, since the next time may be another.
        val ended = MadeKeystore(phone).also { recognisers(it).first(question, Yes.given()) }
        ended.refuses = { IllegalStateException("keystore") }
        assertEquals(Answered.NotAsKnown, recognisers(ended).later(later))
        signs.refuses = { null }
        signs.onSign = { throw IllegalStateException("keystore") }
        assertEquals(Answered.NotAsKnown, recognisers(signs).later(later))
        for (keys in listOf(ended, signs)) assertEquals(1, keys.aliases().size)
    }

    /** "Answer as a new phone": the other one is not told of the key that there was, and knows this phone by the new one alone. */
    @Test
    fun `a phone that answers as a new one has a new key for that pair`() {
        val keys = MadeKeystore(phone)
        val recognisers = recognisers(keys)
        val before = key(recognisers.first(question, Yes.given()))
        // For now only: nothing of it in the answer, and the key stays for the next time.
        assertNull(facts(Answering(keys, AnswerEdition.BASIC, 36) { IntegrityFailure.FAILED }.forNowOnly(question), question).tied)
        assertEquals(1, keys.lasting().size)
        val now = key(recognisers.first(question, Yes.given()))
        assertFalse(before.publicKey == now.publicKey)
        assertEquals(1, keys.lasting().size)
        facts(recognisers.later(later), later, now)
        assertEquals(WhyNot.ANOTHER_KEY, (checker.check(later, (recognisers.later(later) as Answered.Answer).bytes, recognises = true, known = before) as CheckResult.NotMade).why)
        // Where the new one cannot be made, the old one is as it was.
        keys.refuses = { asked -> IllegalStateException("keystore").takeIf { asked.way != null } }
        assertEquals(Answered.NotMade(IntegrityFailure.FAILED), recognisers.first(question, Yes.given()))
        keys.refuses = { null }
        facts(recognisers.later(later), later, now)
    }

    @Test
    fun `the list tells the pairs in an order that says nothing, and each can be forgotten`() {
        val keys = MadeKeystore(phone)
        val recognisers = recognisers(keys)
        for (pair in listOf("90000", "00001", "50000")) keys.leave("datapavan-recognised-at-$pair-1")
        val others = listOf("datapavan-answers", "datapavan-recognised", "datapavan-recognised-at-1234-1", "datapavan-recognised-xt-12345-1", "datapavan-integrity-check-1").onEach(keys::leave)
        assertEquals(listOf("00001", "50000", "90000"), recognisers.pairs())
        assertTrue(recognisers.forget("50000"))
        assertEquals(listOf("00001", "90000"), recognisers.pairs())
        assertTrue(recognisers.forgetAll())
        assertEquals(emptyList<String>(), recognisers.pairs())
        assertEquals("and nothing else is touched", others, keys.aliases())
        // A keystore that does not answer is not one that holds none.
        keys.leave("datapavan-recognised-at-90000-1")
        keys.silent = true
        assertNull(recognisers.pairs())
        for (pair in listOf("90000", "12345")) assertEquals("nor one that says no", Recognisers.Whether.NotTold, recognisers.known(pair))
        assertFalse(recognisers.forgetAll())
        assertFalse(recognisers.forget("90000"))
        assertEquals(Answered.NotMade(IntegrityFailure.FAILED), recognisers.first(question, Yes.given()))
    }

    /** The other phone knows this one by the key that there was until the new answer is on the screen, and by nothing else if it never is. */
    @Test
    fun `the key that there was goes once the answer is shown, and the new one where it is not`() {
        val keys = MadeKeystore(phone)
        val recognisers = recognisers(keys)
        val known = key(recognisers.first(question, Yes.given()))
        val before = keys.aliases()
        fun both(): Boolean = keys.lasting().size == 2 && keys.lasting().containsAll(before)
        var had = false
        for (shows in listOf<(Answered.Answer) -> Boolean>({ had = both(); false }, { had = both(); throw IllegalStateException("no codes") })) {
            had = false
            val answered = try {
                recognisers.first(question, Yes.given(), shows)
            } catch (_: IllegalStateException) {
                null
            }
            assertTrue(had)
            assertTrue("$answered", answered == null || answered == Answered.NotMade(IntegrityFailure.FAILED))
            assertEquals(before, keys.aliases())
            facts(recognisers.later(later), later, known)
        }
        assertTrue(recognisers.first(question, Yes.given()) { had = both(); true } is Answered.Answer)
        assertTrue(had && keys.lasting().size == 1 && before.single() !in keys.lasting())
    }

    /** A process that was killed after it made the second key of a pair and before it deleted the first: nobody has read an answer with the second. */
    @Test
    fun `what a killed process left goes, and the key that the other phone knows stays`() {
        val keys = MadeKeystore(phone)
        val recognisers = recognisers(keys)
        val known = key(recognisers.first(question, Yes.given()))
        keys.leave("datapavan-recognised-at-$both-2")
        keys.leave("datapavan-recognised-at-54321-7")
        keys.leave("datapavan-answer-1")
        facts(recognisers.later(later), later, known)
        keys.leave("datapavan-recognised-at-$both-10")
        keys.leave("datapavan-answer-2")
        recognisers.sweep()
        assertEquals(listOf("datapavan-recognised-at-$both-1", "datapavan-recognised-at-54321-7"), keys.aliases())
        facts(recognisers.later(later), later, known)
    }

    /** What an extraction or another look at the keystore finds: five digits, the way and the place. */
    @Test
    fun `an alias holds nothing but what is needed`() {
        val keys = MadeKeystore(phone).also { recognisers(it).first(question, Yes.given()) }
        assertTrue(keys.lasting().single().matches(Regex("datapavan-recognised-at-[0-9]{5}-1")))
    }
}
