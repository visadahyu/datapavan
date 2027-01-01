package org.visadahyu.datapavan.verifier

import android.content.Context

/**
 * All that the check from a second phone keeps on this one for a later check (ADR 0071, decisions 5 and 7): the phones that it remembers, and the lasting keys by which others recognise it.
 * It goes as a whole with the setting "Keep nothing on this phone" and with a wipe (decision 8; ADR 0047). What is remembered under that setting is in [SessionPhones], which goes with
 * the audit's other memory.
 */
internal object SecondPhoneKept {
    /** Deletes it, through the stores, so that nothing under way writes it again. May wait for the keystore: never on the main thread, but in a wipe that was cut short. */
    fun forget(context: Context) = forget(SealedPhones.of(context)) { recognisersOnThisPhone(context).forgetAll() }

    fun forget(phones: PhonesPlace, keys: () -> Unit) = SecondPhoneStart.sweep({ RememberedPhones.forgetIn(phones) }, keys)
}
