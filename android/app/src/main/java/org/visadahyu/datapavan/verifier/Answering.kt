package org.visadahyu.datapavan.verifier

import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.safety.Stores
import java.security.cert.X509Certificate
import java.util.UUID

/** The keystore operations that an answer needs; AndroidKeyStore on the phone ([AndroidFreshKeys]), a fake in tests. */
interface FreshKeys {
    /** Whether the phone says that it has a secure chip for keys. */
    val hasChip: Boolean

    /**
     * Makes a signing key under [alias] whose attestation carries [challenge]: in the secure [chip], or in the trusted
     * environment. With [model] (Android 12 and later) the attestation also carries the phone's maker and model, which the
     * hardware compares with its factory copy.
     */
    fun make(alias: String, challenge: ByteArray, chip: Boolean, model: Boolean)

    /** The certificate chain of the key under [alias], leaf first; empty when there is none. */
    fun chain(alias: String): List<X509Certificate>

    fun aliases(): List<String>

    fun delete(alias: String)
}

/** What the checked phone has for the other one. */
sealed interface Answered {
    /** An answer in the format that both know, to be parted into codes ([AnswerCodes]); [isTied] where a lasting key stands behind it, which the other phone may know this one by. */
    class Answer(val bytes: ByteArray, val isTied: Boolean = false) : Answered

    /** No key could be made; among the reasons is the phone that has to reach Google first ([IntegrityFailure.KEYS_UNAVAILABLE], ADR 0071, decision 10). */
    data class NotMade(val why: IntegrityFailure) : Answered

    /**
     * There is no lasting key for that pair that works: none was made, it was forgotten, or Android lets it be used no more, as after a change of how the system is started. This phone
     * can answer as a new one, which is for its owner to say ([Recognisers.later]).
     */
    data object NotAsKnown : Answered
}

/**
 * The checked phone's side of a check "for now only" (ADR 0071, decision 3): a fresh key for the question, which the secure
 * hardware vouches for, and its certificates as the answer. The key is deleted as soon as they are read, whatever happened,
 * and what a killed process left is deleted before the next ([sweep]), so that nothing of a check stays on the phone.
 *
 * A key that states the phone's model (Android 12 and later) is tried first, in the secure chip and then in the trusted
 * environment, and only then one without, in the same order: many phones do not offer the model, and refuse the whole key for
 * it, some in one of the two places alone. At a first check the model is the only thing that speaks against another phone's
 * answer, and a chip adds little to a key that is deleted at once (ADR 0071, "As built"; decision 5's order is the lasting key's).
 */
class Answering(
    private val keys: FreshKeys,
    private val edition: AnswerEdition,
    /** The Android version (`Build.VERSION.SDK_INT`). */
    private val sdk: Int,
    /** What a failure of the keystore means (`HardwareCheck.failureOf`). */
    private val failure: (Exception) -> IntegrityFailure,
) {
    fun forNowOnly(question: Question): Answered = synchronized(LOCK) {
        sweep()
        var why = IntegrityFailure.FAILED
        val places = (if (keys.hasChip) listOf(true, false) else listOf(false)).toMutableList()
        for (model in if (sdk >= ANDROID_12) listOf(true, false) else listOf(false)) {
            for (chip in places.toList()) {
                val failed = try {
                    answer(question, chip, model)?.let { return Answered.Answer(it) }
                    IntegrityFailure.FAILED
                } catch (error: Exception) {
                    failure(error)
                }
                if (failed != IntegrityFailure.FAILED) {
                    // Google gave this place no certificates: asking it without the model would not change that. The last such
                    // reason is told, the trusted environment's, which every phone has.
                    why = failed
                    places -= chip
                }
            }
        }
        Answered.NotMade(why)
    }

    /** The answer with a key made as asked, or null where its certificates make none. */
    private fun answer(question: Question, chip: Boolean, model: Boolean): ByteArray? {
        val alias = "$ALIAS_PREFIX-${UUID.randomUUID()}"
        val chain = try {
            keys.make(alias, question.challenge(Question.Role.FRESH), chip, model)
            keys.chain(alias)
        } finally {
            delete(alias)
        }
        return packed(AnswerInside.write(edition, withoutRoot(chain)))
    }

    /** Deletes the keys of answers that did not finish, as when the app was killed during one. */
    fun sweep() = synchronized(LOCK) {
        val left = try {
            keys.aliases().filter { it.startsWith("$ALIAS_PREFIX-") }
        } catch (_: Exception) {
            emptyList()
        }
        left.forEach(::delete)
    }

    private fun delete(alias: String) {
        try {
            keys.delete(alias)
        } catch (_: Exception) {
            // Nothing to delete, or a keystore that fails: the next sweep takes it.
        }
    }

    companion object {
        /** An alias of its own for each key, and not the audit's, whose sweep could take a key from under an answer. */
        const val ALIAS_PREFIX = Stores.ANSWER_KEY_PREFIX

        /** API 31: device properties in an attestation (`setDevicePropertiesAttestationIncluded`). */
        private const val ANDROID_12 = 31

        /** One answer at a time in the process, so that the sweep of one never takes the key of another. */
        internal val LOCK = Any()

        /** The DER of [chain] as it is sent: the other phone holds Google's root, and believes none that it is sent. */
        internal fun withoutRoot(chain: List<X509Certificate>): List<ByteArray> =
            (if (chain.lastOrNull()?.let { it.issuerX500Principal == it.subjectX500Principal } == true) chain.dropLast(1) else chain).map { it.encoded }

        /** [inside] as an answer, or null where there is none or the codes do not hold it. */
        internal fun packed(inside: ByteArray?): ByteArray? = inside?.let(AnswerPacking::pack)?.takeIf { it.size <= AnswerCodes.LONGEST }
    }
}
