package org.visadahyu.datapavan.verifier

import org.visadahyu.datapavan.audit.AttestationFields
import java.io.File

/**
 * Every statement that the tests' phones make, by name, and the engine's own reading of each. The table's records are what the Rust parser
 * gives for these bytes (`core/jni`'s test holds them to it), so the check is tested with the parser that ships and not with a stand-in, which
 * would read as its author expects.
 */
internal object MadeStatements {
    /** The question that the tests' phones answer: format 1, pair 12345, sixteen digits, and the two that check them. */
    val QUESTION: Question = requireNotNull(Question.read("1123 4501 2345 6789 0123 4520"))

    /** The same pair's question of another time. */
    val OTHER_QUESTION: Question = requireNotNull(Question.read("1123 4598 7654 3210 9876 5406"))

    private val asked = Statement(QUESTION.challenge(Question.Role.FRESH))
    private fun app(packageName: String, signer: String) = asked.copy(software = Statement.asked(packageName, signer))
    private const val BASIC = "org.visadahyu.datapavan"
    private const val ANOTHER_KEY = "0101010101010101010101010101010101010101010101010101010101010101"

    private val lasting = Statement(QUESTION.challenge(Question.Role.LASTING))
    private val attests = lasting.withHardware(Statement.purpose(7))

    /**
     * An attest key whose statement has one value of decision 6 otherwise than "basic" has it, and is sound in all else: by that value. In a first answer beside "basic" each makes two
     * statements that one phone does not give.
     */
    val OTHERWISE: Map<String, Statement> = linkedMapOf(
        "level" to attests.copy(level = 2),
        "lock state" to attests.withHardware(Statement.ROOT_OF_TRUST to Statement.rootOfTrust(locked = false, boot = 0)),
        "boot state" to attests.withHardware(Statement.ROOT_OF_TRUST to Statement.rootOfTrust(locked = true, boot = 1)),
        "boot key" to attests.withHardware(Statement.ROOT_OF_TRUST to Statement.rootOfTrust(locked = true, boot = 0, key = 0xcc)),
        "boot hash" to attests.withHardware(Statement.ROOT_OF_TRUST to Statement.rootOfTrust(locked = true, boot = 0, hash = 0xdd)),
        "state" to attests.withoutHardware(Statement.ROOT_OF_TRUST),
        "version" to attests.withHardware(Statement.OS_VERSION to Der.integer(150_000)),
        "system patch" to attests.withHardware(Statement.OS_PATCH_LEVEL to Der.integer(202_609)),
        "vendor patch" to attests.withHardware(Statement.VENDOR_PATCH_LEVEL to Der.integer(20_260_905)),
        "boot patch" to attests.withHardware(Statement.BOOT_PATCH_LEVEL to Der.integer(20_260_901)),
    )

    /** What a key that was made without the phone's model states: a lasting one always, and a fresh one where the phone refused it with the model. */
    fun withoutModel(statement: Statement) = statement.withoutHardware(710, 711, 712, Statement.MANUFACTURER, Statement.MODEL)

    val ALL: Map<String, Statement> = linkedMapOf(
        "basic" to asked,
        "play" to app("org.visadahyu.datapavan.lite", Statement.PLAY_KEY),
        "advanced" to app("org.visadahyu.datapavan.advanced", Statement.ADVANCED_KEY),
        "secure chip" to asked.copy(level = 2),
        "unlocked" to asked.withHardware(Statement.ROOT_OF_TRUST to Statement.rootOfTrust(locked = false, boot = 2, key = 0)),
        "a system of its own" to asked.withHardware(Statement.ROOT_OF_TRUST to Statement.rootOfTrust(locked = true, boot = 1, key = 0xcc)),
        // Android 10 and 11, on Keymaster 4: no model can be asked for.
        "no model" to asked.copy(version = 4).withoutHardware(710, 711, 712, Statement.MANUFACTURER, Statement.MODEL),
        "model before KeyMint" to asked.copy(version = 4),
        "model without its maker" to asked.withoutHardware(Statement.MANUFACTURER),
        "a maker without a model" to asked.withoutHardware(Statement.MODEL),
        "another question" to Statement(OTHER_QUESTION.challenge(Question.Role.FRESH)),
        "the lasting key's challenge" to Statement(QUESTION.challenge(Question.Role.LASTING)),
        "software" to asked.copy(level = 0, software = asked.software + asked.hardware, hardware = emptyMap()),
        "another app" to app("org.example.app", ANOTHER_KEY),
        "another app with Datapavan's key" to app("org.example.app", Statement.BASIC_KEY),
        "another signer" to app(BASIC, ANOTHER_KEY),
        "Advanced's key on Basic" to app(BASIC, Statement.ADVANCED_KEY),
        "two packages" to asked.copy(software = Statement.asked(listOf(BASIC, "org.example.app"), listOf(Statement.BASIC_KEY))),
        "two signers" to asked.copy(software = Statement.asked(listOf(BASIC), listOf(Statement.BASIC_KEY, ANOTHER_KEY))),
        "no app" to asked.copy(software = emptyMap()),
        "the state by the system alone" to asked.toldBySystemAlone(Statement.ROOT_OF_TRUST),
        "the rest by the system alone" to asked.toldBySystemAlone(
            Statement.OS_VERSION, Statement.OS_PATCH_LEVEL, Statement.VENDOR_PATCH_LEVEL, Statement.BOOT_PATCH_LEVEL, Statement.MANUFACTURER, Statement.MODEL,
        ),
        // The lasting keys of a first answer: one that attests, and above, "the lasting key's challenge", one that signs.
        "an attest key" to attests,
        "an attest key in the chip" to attests.copy(level = 2),
        "a signing key in the chip" to lasting.copy(level = 2),
        "an attest key in software" to attests.copy(level = 0, software = attests.software + attests.hardware, hardware = emptyMap()),
        "an attest key that signs too" to lasting.withHardware(Statement.purpose(2, 7)),
        "an attest key by the system's word" to attests.toldBySystemAlone(Statement.PURPOSE),
        "an attest key that was brought in" to attests.withHardware(Statement.ORIGIN to Der.integer(2)),
        "an attest key of no told origin" to attests.toldBySystemAlone(Statement.ORIGIN),
        "a signing key that was brought in" to lasting.withHardware(Statement.ORIGIN to Der.integer(2)),
        "an attest key of a fresh key's challenge" to asked.withHardware(Statement.purpose(7)),
        "another app's attest key" to attests.copy(software = Statement.asked("org.example.app", ANOTHER_KEY)),
        "Play's attest key" to attests.copy(software = Statement.asked("org.visadahyu.datapavan.lite", Statement.PLAY_KEY)),
        "Play's attest key by its other signer" to attests.copy(software = Statement.asked("org.visadahyu.datapavan.lite", Statement.PLAYS_OTHER_KEY)),
        // And the fresh ones beside them.
        "a fresh key that signs and attests" to asked.withHardware(Statement.purpose(2, 7)),
        "a fresh key that was brought in" to asked.withHardware(Statement.ORIGIN to Der.integer(2)),
        // At a later check.
        "another question, in the chip" to Statement(OTHER_QUESTION.challenge(Question.Role.FRESH), level = 2),
        "another question, in software" to Statement(OTHER_QUESTION.challenge(Question.Role.FRESH)).let { it.copy(level = 0, software = it.software + it.hardware, hardware = emptyMap()) },
        "another question, unlocked" to Statement(OTHER_QUESTION.challenge(Question.Role.FRESH)).withHardware(Statement.ROOT_OF_TRUST to Statement.rootOfTrust(locked = false, boot = 2, key = 0)),
        "another question, after an update" to Statement(OTHER_QUESTION.challenge(Question.Role.FRESH)).withHardware(
            Statement.ROOT_OF_TRUST to Statement.rootOfTrust(locked = true, boot = 0, hash = 0xdd), Statement.OS_PATCH_LEVEL to Der.integer(202_701),
        ),
        "another question, by a fresh key that attests" to Statement(OTHER_QUESTION.challenge(Question.Role.FRESH)).withHardware(Statement.purpose(7)),
        "another question, in Advanced" to Statement(OTHER_QUESTION.challenge(Question.Role.FRESH), software = Statement.asked("org.visadahyu.datapavan.advanced", Statement.ADVANCED_KEY)),
        "another question's attest key" to Statement(OTHER_QUESTION.challenge(Question.Role.LASTING)).withHardware(Statement.purpose(7)),
        // As a phone makes them: the lasting keys without the model, and the fresh ones where it refused them with it.
        "an attest key, no model" to withoutModel(attests),
        "an attest key in the chip, no model" to withoutModel(attests.copy(level = 2)),
        "a signing key, no model" to withoutModel(lasting),
        "a signing key in the chip, no model" to withoutModel(lasting.copy(level = 2)),
        "a fresh key, no model" to withoutModel(asked),
        "a fresh key in the chip, no model" to withoutModel(asked.copy(level = 2)),
        "another question, no model" to withoutModel(Statement(OTHER_QUESTION.challenge(Question.Role.FRESH))),
        "another question, in the chip, no model" to withoutModel(Statement(OTHER_QUESTION.challenge(Question.Role.FRESH), level = 2)),
    ) + OTHERWISE.mapKeys { (value, _) -> "an attest key, with another $value" }

    fun of(name: String): Statement = ALL.getValue(name)

    /** The table: a statement's extension and the engine's record of it, both in hex, by name. */
    val TABLE: Map<String, Pair<String, String>> = File("../../core/engine/testdata/answer/statements.tsv").readLines()
        .filter { !it.startsWith("#") }.map { it.split('\t') }.associate { (name, extension, record) -> name to (extension to record) }

    private val records = TABLE.values.toMap()

    /** What the engine makes of [extension]: only of a statement in the table. */
    fun parse(extension: ByteArray): AttestationFields? {
        val record = requireNotNull(records[hex(extension)]) { "a statement that is not in the engine's table" }
        return AttestationFields.decode(record.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
    }

    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}
