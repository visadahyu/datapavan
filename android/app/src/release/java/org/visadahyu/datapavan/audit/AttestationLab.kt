package org.visadahyu.datapavan.audit

import android.content.Context

/** Release builds log nothing of the hardware check; the debug build's lab record is in src/debug (ADR 0040). */
object AttestationLab {
    @Suppress("UNUSED_PARAMETER")
    fun recorder(context: Context): (AttestationSeen) -> Unit = { _ -> }

    /** Release builds never run the second key but where the first answer is confirmed. */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    fun asksForModel(context: Context): Boolean = false
}
