package org.visadahyu.datapavan.core

/**
 * Entry point to the Rust engine (`libdatapavan.so`).
 *
 * The JNI surface is kept deliberately small: every function here is a boundary where
 * untrusted data may cross, so each one must be reviewed like a public API.
 */
internal object NativeCore {
    init {
        System.loadLibrary("datapavan")
    }

    /** Version of the Rust engine, e.g. `0.1.0`. */
    @JvmStatic
    external fun version(): String

    /**
     * Decodes the `KeyDescription` extension of a key-attestation certificate (untrusted input,
     * parsed in Rust), and throws a `RuntimeException` on malformed input. Returns the record that
     * [org.visadahyu.datapavan.audit.AttestationFields.decode] reads.
     */
    @JvmStatic
    external fun parseAttestation(extension: ByteArray): ByteArray

    /**
     * Reads the inside of the answer that another phone gave to a check (untrusted input, read in Rust; ADR 0071), once it is
     * joined and unpacked. Returns the numbers that [org.visadahyu.datapavan.verifier.AnswerInside.read] reads.
     */
    @JvmStatic
    external fun readAnswer(inside: ByteArray): IntArray

    /**
     * Reads the tracker signatures (`data/exodus/trackers.tsv`) into the engine for [scanDex],
     * replacing any loaded before, and returns the number of trackers. Throws a `RuntimeException`
     * on malformed data.
     */
    @JvmStatic
    external fun loadTrackers(tsv: String): Int

    /**
     * Finds the loaded trackers in one DEX file of another app (untrusted input, parsed in Rust).
     * Returns `[n, e1..en, r1..rm]`: n embedded εxodus ids, then the referenced ids, which include
     * the embedded ones. Throws a `RuntimeException` on a malformed file.
     */
    @JvmStatic
    external fun scanDex(dex: ByteArray): IntArray

    /**
     * Like [scanDex], for a DEX file that the caller mapped read-only from an APK: [length] bytes at
     * [address]. The mapping must stay in place until the call returns.
     */
    @JvmStatic
    external fun scanMappedDex(address: Long, length: Int): IntArray

    /**
     * Checks the signature of a data pack (untrusted input, read in Rust) against [keys], signify
     * public key lines separated by `\n`, and only then reads its header. Returns the layout that
     * [org.visadahyu.datapavan.datapack.PackReader] decodes, or `[code]` for a refused pack.
     */
    @JvmStatic
    external fun readDataPack(pack: ByteArray, keys: String): IntArray

    /** Reads the header of a bare payload, the app's own data from the APK; as [readDataPack]. */
    @JvmStatic
    external fun readDataPayload(payload: ByteArray): IntArray

    /**
     * Checks a proof of the public record of releases, or a list of them (untrusted input, read in Rust; ADR 0062). [files]
     * are the SHA-256 of the files asked about and [names] their names on a list, [keys] the submit keys, 32 bytes each,
     * and [policies] the policies' texts with [table]'s row for each. Returns the numbers that
     * [org.visadahyu.datapavan.audit.ProofAnswer.decode] reads.
     */
    @JvmStatic
    external fun checkProofs(text: ByteArray, files: ByteArray, names: String, keys: ByteArray, policies: ByteArray, table: String): LongArray
}

/** The audit's Rust reader of data packs, for [org.visadahyu.datapavan.datapack.DataPackStore] in the shared module. */
internal object NativePacks : org.visadahyu.datapavan.datapack.PackNative {
    override fun readDataPack(pack: ByteArray, keys: String): IntArray = NativeCore.readDataPack(pack, keys)

    override fun readDataPayload(payload: ByteArray): IntArray = NativeCore.readDataPayload(payload)
}
