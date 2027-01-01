package org.visadahyu.datapavan.audit

/**
 * A key that enters the project's files in the public record of releases (ADR 0062, decision 2): its 32 bytes in hex.
 * [stillGoodFor] is null while the key is in use. For one the project has stopped using, a stolen one, it holds the
 * SHA-256 of every file entered under it that the project still stands behind; a proof of any other file counts for
 * nothing.
 */
internal class SubmitKey(val publicKey: String, val stillGoodFor: Set<String>? = null)

/**
 * The submit keys pinned in this build. They change only with a release of the app: no data pack can add, replace or end
 * one, since whoever holds the data-signing key could otherwise bring a submit key of their own, which nobody watches.
 */
internal object SubmitKeys {
    /** The project's own, made offline (docs/RELEASE.md, "Once"). */
    private val PROJECT: List<SubmitKey> = listOf(
        SubmitKey("e8a40fdc781f236decf78d81963f69f6047c7a5635c4d7367866309c98e66a08"),
    )

    /** With the made-up log's in debug builds alone ([TestRecord]). */
    val ALL: List<SubmitKey> = PROJECT + TestRecord.KEYS
}
