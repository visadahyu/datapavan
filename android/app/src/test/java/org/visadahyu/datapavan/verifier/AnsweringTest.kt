package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.IntegrityFailure
import java.security.cert.X509Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** A keystore whose hardware answers as [attest] says for a key in the chip or not, with the model or not, and a challenge. */
internal class FakeKeys(
    override val hasChip: Boolean = false,
    private val attest: (chip: Boolean, model: Boolean, challenge: ByteArray) -> List<X509Certificate>,
) : FreshKeys {
    val held = linkedMapOf<String, List<X509Certificate>>()
    val made = mutableListOf<Pair<Boolean, Boolean>>()
    val aliasesMade = mutableListOf<String>()
    val challenges = mutableListOf<ByteArray>()
    var onChain: () -> Unit = {}

    override fun make(alias: String, challenge: ByteArray, chip: Boolean, model: Boolean) {
        made += chip to model
        aliasesMade += alias
        challenges += challenge
        // A keystore may have written the key when it fails.
        held[alias] = emptyList()
        held[alias] = attest(chip, model, challenge)
    }

    override fun chain(alias: String): List<X509Certificate> {
        onChain()
        return held.getValue(alias)
    }
    override fun aliases() = held.keys.toList()
    override fun delete(alias: String) {
        held.remove(alias)
    }
}

class AnsweringTest {
    private val phone = MadeCertificates.factoryPhone(MadeCertificates.root())
    private val chain = phone.attest(MadeStatements.of("basic"))
    private val question = MadeStatements.QUESTION

    private class NoKeys : Exception()

    private fun answering(keys: FreshKeys, sdk: Int = 36, edition: AnswerEdition = AnswerEdition.BASIC) =
        Answering(keys, edition, sdk) { if (it is NoKeys) IntegrityFailure.KEYS_UNAVAILABLE else IntegrityFailure.FAILED }

    private fun inside(answered: Answered): AnswerInside {
        val bytes = (AnswerPacking.unpack((answered as Answered.Answer).bytes) as AnswerPacking.Unpacked.Inside).bytes
        return (AnswerInside.read(bytes, EngineStandIn.readAnswer(bytes)) as AnswerInside.Read.Whole).inside
    }

    @Test
    fun `an answer holds the edition and the certificates without the root`() {
        for (edition in AnswerEdition.entries) {
            val inside = inside(answering(FakeKeys { _, _, _ -> chain }, edition = edition).forNowOnly(question))
            assertEquals(edition, inside.edition)
            assertEquals(chain.dropLast(1).map { MadeStatements.hex(it.encoded) }, inside.certificates.map(MadeStatements::hex))
        }
        // A keystore that gives no root: nothing is left out.
        val inside = inside(answering(FakeKeys { _, _, _ -> chain.dropLast(1) }).forNowOnly(question))
        assertEquals(3, inside.certificates.size)
    }

    @Test
    fun `the hardware signs the question's challenge for a fresh key`() {
        val keys = FakeKeys { _, _, _ -> chain }
        answering(keys).forNowOnly(question)
        assertArrayEquals(question.challenge(Question.Role.FRESH), keys.challenges.single())
    }

    @Test
    fun `the model is asked for in both places before either answers without it, the secure chip first`() {
        val keys = FakeKeys(hasChip = true) { _, _, _ -> throw IllegalStateException("keystore") }
        assertEquals(Answered.NotMade(IntegrityFailure.FAILED), answering(keys).forNowOnly(question))
        assertEquals(listOf(true to true, false to true, true to false, false to false), keys.made)
        // Whatever answers first is the answer.
        for (first in keys.made.toList()) {
            val some = FakeKeys(hasChip = true) { chip, model, _ -> if (chip to model == first) chain else throw IllegalStateException("keystore") }
            assertTrue(answering(some).forNowOnly(question) is Answered.Answer)
            assertEquals(first, some.made.last())
        }
    }

    @Test
    fun `no chip is asked for where the phone has none, and no model before Android 12`() {
        fun asked(hasChip: Boolean, sdk: Int) = FakeKeys(hasChip) { _, _, _ -> throw IllegalStateException("keystore") }.also { answering(it, sdk).forNowOnly(question) }.made
        assertEquals(listOf(false to true, false to false), asked(hasChip = false, sdk = 31))
        assertEquals(listOf(true to false, false to false), asked(hasChip = true, sdk = 30))
        assertEquals(listOf(false to false), asked(hasChip = false, sdk = 29))
    }

    @Test
    fun `a phone without certificates says so, and is not asked again without the model`() {
        val none = FakeKeys(hasChip = true) { _, _, _ -> throw NoKeys() }
        assertEquals(Answered.NotMade(IntegrityFailure.KEYS_UNAVAILABLE), answering(none).forNowOnly(question))
        assertEquals(listOf(true to true, false to true), none.made)
        // The chip has none, and the trusted environment answers, with the model or without; the chip is not asked twice.
        val other = FakeKeys(hasChip = true) { chip, _, _ -> if (chip) throw NoKeys() else chain }
        assertTrue(answering(other).forNowOnly(question) is Answered.Answer)
        val plain = FakeKeys(hasChip = true) { chip, model, _ -> if (chip) throw NoKeys() else if (model) throw IllegalStateException("keystore") else chain }
        assertTrue(answering(plain).forNowOnly(question) is Answered.Answer)
        assertEquals(listOf(true to true, false to true, false to false), plain.made)
        // The chip has none, and the trusted environment fails for no reason it gives: the one reason there is, is told.
        val fails = FakeKeys(hasChip = true) { chip, _, _ -> throw if (chip) NoKeys() else IllegalStateException("keystore") }
        assertEquals(Answered.NotMade(IntegrityFailure.KEYS_UNAVAILABLE), answering(fails).forNowOnly(question))
    }

    @Test
    fun `certificates that make no answer are passed over`() {
        for (useless in listOf(emptyList(), List(6) { chain[0] })) {
            val keys = FakeKeys(hasChip = true) { chip, _, _ -> if (chip) useless else chain }
            assertTrue(answering(keys).forNowOnly(question) is Answered.Answer)
            assertEquals(Answered.NotMade(IntegrityFailure.FAILED), answering(FakeKeys { _, _, _ -> useless }).forNowOnly(question))
        }
    }

    @Test
    fun `every key is deleted, whatever happened, and has an alias of its own`() {
        val sound = FakeKeys(hasChip = true) { _, _, _ -> chain }
        val failing = FakeKeys(hasChip = true) { _, _, _ -> throw IllegalStateException("keystore") }
        val unread = FakeKeys(hasChip = true) { _, _, _ -> chain }.apply { onChain = { throw IllegalStateException("keystore") } }
        for (keys in listOf(sound, failing, unread)) {
            answering(keys).forNowOnly(question)
            assertEquals(emptyList<String>(), keys.aliases())
            assertEquals(keys.aliasesMade.size, keys.aliasesMade.toSet().size)
            assertTrue(keys.aliasesMade.all { it.startsWith("datapavan-answer-") })
        }
        // Not an exception that anything here catches.
        val broken = FakeKeys { _, _, _ -> chain }.apply { onChain = { throw OutOfMemoryError() } }
        assertThrows(OutOfMemoryError::class.java) { answering(broken).forNowOnly(question) }
        assertEquals(emptyList<String>(), broken.aliases())
    }

    /** A process that was killed between making a key and deleting it: the next answer deletes it, and [Answering.sweep] alone does. */
    @Test
    fun `a key that a killed process left is deleted, and no other`() {
        val others = listOf("datapavan-integrity-check-1", "network-log", "datapavan-answers", "datapavan-answer")
        fun left() = FakeKeys { _, _, _ -> chain }.apply { (others + "datapavan-answer-1" + "datapavan-answer-2").forEach { held[it] = chain } }
        assertEquals(others, left().also { answering(it).forNowOnly(question) }.aliases())
        assertEquals(others, left().also { answering(it).sweep() }.aliases())
    }

    /** Each answer sweeps first: were two made at once, the second would delete the key of the first before its certificates are read. */
    @Test
    fun `one answer is made at a time`() {
        val made = CountDownLatch(1)
        val otherDone = CountDownLatch(1)
        val calls = AtomicInteger()
        val keys = FakeKeys { _, _, _ -> chain }.apply {
            onChain = {
                if (calls.getAndIncrement() == 0) {
                    made.countDown()
                    // Long enough for the other to run through, were it let in; it is not, so this wait runs out.
                    otherDone.await(500, TimeUnit.MILLISECONDS)
                }
            }
        }
        val first = FutureTask { answering(keys).forNowOnly(question) }.also { Thread(it).start() }
        assertTrue(made.await(5, TimeUnit.SECONDS))
        val other = FutureTask { answering(keys).forNowOnly(question).also { otherDone.countDown() } }.also { Thread(it).start() }
        assertTrue(first.get(5, TimeUnit.SECONDS) is Answered.Answer)
        assertTrue(other.get(5, TimeUnit.SECONDS) is Answered.Answer)
        assertEquals(2, keys.made.size)
        assertEquals(emptyList<String>(), keys.aliases())
    }

    @Test
    fun `a keystore that cannot list or delete does not stop an answer`() {
        val keys = FakeKeys { _, _, _ -> chain }
        val stubborn = object : FreshKeys by keys {
            override fun aliases(): List<String> = throw IllegalStateException("keystore")
            override fun delete(alias: String) = throw IllegalStateException("keystore")
        }
        assertTrue(answering(stubborn).forNowOnly(question) is Answered.Answer)
    }
}
