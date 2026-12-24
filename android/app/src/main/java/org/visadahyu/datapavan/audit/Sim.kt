package org.visadahyu.datapavan.audit

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

/** What Android says of the default SIM, as far as an app without a permission is told (ADR 0050, decision 1). */
enum class SimState {
    /** The device has no mobile radio. */
    NO_RADIO,

    /** No SIM, and no eSIM in use. */
    ABSENT,

    /** The SIM waits for its PIN or its PUK. */
    LOCKED,

    READY,

    /**
     * Anything else: not read yet, off, the radio off, a card in error or no answer; and an eSIM chip with no eSIM in use,
     * whose slot Android calls not ready rather than absent.
     */
    UNREADABLE,
}

/**
 * The phone's default SIM when its card is shown (ADR 0050, decision 1): its operator, and whether it gives Datapavan
 * carrier privileges. Held in memory while the card is on the screen, never kept. It never holds a phone number, an IMSI, an
 * ICCID or an IMEI: Android keeps those behind permissions no edition asks for, and the build refuses every call of Android's
 * telephony but the ones [SimCollector] makes (app/build.gradle.kts, `simCardCalls`).
 */
data class SimFacts(
    val state: SimState,
    /** The operator's name: the SIM's own, or, where it has none or the operator says so, Android's settings for it. */
    val operatorName: String? = null,
    /** The operator's name in Android's own list of operators. */
    val carrierName: String? = null,
    val mcc: String? = null,
    val mnc: String? = null,
    /** The country of the SIM's operator, two capital letters of ISO 3166-1. */
    val country: String? = null,
    /** Whether airplane mode is on, said only where the SIM cannot be read. */
    val airplaneMode: Boolean = false,
    /** Whether the SIM gives Datapavan carrier privileges; null where Android cannot tell yet or did not answer. */
    val carrierPrivileges: Boolean? = null,
)

/**
 * [SimFacts] from what Android answered, each value null where its call failed. An operator's name and codes are defined
 * for a ready SIM only (TelephonyManager), so they count in no other state. Android answers "no" to the question of carrier
 * privileges both when the SIM gives none and when its rules are not read, so a "no" counts only for a SIM that is ready
 * or absent. Even then the rules can have failed to load, or not be loaded yet, which Android does not tell an app: the words
 * say that Android names none.
 */
internal fun simFacts(
    mobile: Boolean,
    state: Int?,
    operatorName: String?,
    carrierName: String?,
    operatorCode: String?,
    country: String?,
    airplaneMode: Boolean,
    carrierPrivileges: Boolean?,
): SimFacts {
    if (!mobile) return SimFacts(SimState.NO_RADIO)
    val read = when (state) {
        TelephonyManager.SIM_STATE_READY -> SimState.READY
        TelephonyManager.SIM_STATE_ABSENT -> SimState.ABSENT
        TelephonyManager.SIM_STATE_PIN_REQUIRED, TelephonyManager.SIM_STATE_PUK_REQUIRED -> SimState.LOCKED
        else -> SimState.UNREADABLE
    }
    val told = carrierPrivileges.takeIf { it == true || read == SimState.READY || read == SimState.ABSENT }
    if (read != SimState.READY) return SimFacts(read, airplaneMode = airplaneMode, carrierPrivileges = told)
    val code = operatorCode?.takeIf(OPERATOR_CODE::matches)
    return SimFacts(
        state = read,
        // Both names are another party's text: without what could reorder the words around them, and cut.
        operatorName = operatorName?.let(::shownValue)?.ifEmpty { null },
        carrierName = carrierName?.let(::shownValue)?.ifEmpty { null },
        mcc = code?.take(MCC_DIGITS),
        mnc = code?.drop(MCC_DIGITS),
        country = country?.takeIf(COUNTRY::matches)?.uppercase(java.util.Locale.ROOT),
        airplaneMode = airplaneMode,
        carrierPrivileges = told,
    )
}

/** A mobile country code of three digits and a network code of two or three, in ASCII digits. */
private val OPERATOR_CODE = Regex("[0-9]{5,6}")
private const val MCC_DIGITS = 3
private val COUNTRY = Regex("[A-Za-z]{2}")

/**
 * Reads the default SIM with calls that need no permission on Android 10 to 17 (AOSP's TelephonyManager and
 * PhoneInterfaceManager at the releases docs/YOUR-NUMBER.md names).
 *
 * Every call goes to one subscription, Android's default (the one for calls, or for data where the device makes none),
 * since on a phone with two SIMs the plain calls answer for different ones: `getSimOperator` for the data SIM,
 * `getSimOperatorName` for the default. An eSIM in use answers as a card does, and nothing here tells which it is. The
 * second SIM is not asked for (ADR 0050).
 */
internal class SimCollector(private val context: Context) {
    fun collect(): SimFacts {
        val mobile = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        val phone = if (mobile) answered { defaultSim() } else null
        return simFacts(
            mobile = mobile,
            state = answered { phone?.simState },
            operatorName = answered { phone?.simOperatorName },
            carrierName = answered { phone?.simCarrierIdName?.toString() },
            operatorCode = answered { phone?.simOperator },
            country = answered { phone?.simCountryIso },
            airplaneMode = answered { Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) } == 1,
            carrierPrivileges = answered { phone?.hasCarrierPrivileges() },
        )
    }

    private fun defaultSim(): TelephonyManager? {
        val phone = context.getSystemService(TelephonyManager::class.java)
        val default = SubscriptionManager.getDefaultSubscriptionId()
        return if (SubscriptionManager.isUsableSubscriptionId(default)) phone?.createForSubscriptionId(default) else phone
    }

    /**
     * One answer, or null where the call throws: from Android 15 on it can be UnsupportedOperationException, on a device
     * that declares no subscriptions, and a maker's own telephony may throw what AOSP's does not.
     */
    private fun <T> answered(call: () -> T?): T? = try {
        call()
    } catch (_: RuntimeException) {
        null
    }
}
