package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.datapack.PackRefusal
import org.visadahyu.datapavan.datapack.TrustChange

/** What the data sources screen says of each refused pack. */
class DataSourcesTest {
    @Test
    fun `each refusal says why`() {
        val expected = mapOf(
            PackRefusal.TOO_LARGE to R.string.data_refused_too_large,
            PackRefusal.NOT_SIGNED to R.string.data_refused_not_signed,
            PackRefusal.UNKNOWN_KEY to R.string.data_refused_unknown_key,
            PackRefusal.BAD_SIGNATURE to R.string.data_refused_bad_signature,
            PackRefusal.NOT_PACK to R.string.data_refused_invalid,
            PackRefusal.UNSUPPORTED_VERSION to R.string.data_refused_unsupported,
            PackRefusal.INVALID_HEADER to R.string.data_refused_invalid,
            PackRefusal.INVALID_KEY to R.string.data_refused_invalid,
            PackRefusal.NOT_NEWER to R.string.data_refused_not_newer,
            PackRefusal.NO_TRUSTED_KEYS to R.string.data_import_unavailable,
            PackRefusal.UNREADABLE to R.string.data_refused_unreadable,
            // Signed and whole, so not "damaged": it says the list's date is missing.
            PackRefusal.UNDATED_DATASET to R.string.data_refused_undated,
            PackRefusal.DATED_AFTER_PACK to R.string.data_refused_list_after_pack,
        )
        assertEquals(PackRefusal.entries.toSet(), expected.keys)
        assertEquals(expected, PackRefusal.entries.associateWith(::refusalText))
    }

    /** Each change of trust an imported pack can make has words of its own (the threat model's fixes, M10). */
    @Test
    fun `each change of trust is told in its own words`() {
        val expected = mapOf(
            TrustChange.ODOH to R.string.data_trust_odoh,
            TrustChange.DNS_PRESETS to R.string.data_trust_dns,
            TrustChange.ROOTS to R.string.data_trust_roots,
            TrustChange.REVOCATIONS_REMOVED to R.string.data_trust_revocations,
            TrustChange.SYSTEM_KEYS_REMOVED to R.string.data_trust_system_keys,
            TrustChange.RECORD_POLICIES to R.string.data_trust_record,
            TrustChange.SIGNING_KEY to R.string.data_trust_key,
        )
        assertEquals(TrustChange.entries.toSet(), expected.keys)
        assertEquals(expected, TrustChange.entries.associateWith(::trustChangeText))
    }
}
