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
    )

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
