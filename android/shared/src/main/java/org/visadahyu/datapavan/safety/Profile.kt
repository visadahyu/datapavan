package org.visadahyu.datapavan.safety

import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** ADR 0047's switch, "Keep nothing on this phone", as its file holds it. */
enum class ProfileValue(internal val word: String) {
    /** The question was never answered. */
    UNASKED("unasked"),
    ON("on"),
    OFF("off"),
}

/** The three answers to ADR 0047's question (decision 1), which are never stored as such. */
enum class ProfileAnswer { YES, NO, UNSURE }

/**
 * ADR 0047's profile for phones that may be searched (W9, part 1, decision 1). One file, `noBackupFilesDir/profile`,
 * holds only `unasked`, `on` or `off` ([ProfileValue]), read from the disk at every read ([LockedFile]). The answer to
 * the question is never kept: "Yes" and "I'm not sure" both store `on`, so that an extraction cannot tell a user who
 * expects a search from one who was unsure ([answer]).
 *
 * Unasked, Advanced reads the switch as on, the safer error, and Basic as off, so that 0.1.x users' journals do not
 * change before Basic's own question asks (part 3) ([on]).
 *
 * After a write, each process is told by an explicit intent to a receiver of its own that is not exported
 * (`org.visadahyu.datapavan.ProfileReceiver`, and in Advanced `org.visadahyu.datapavan.network.ProfileReceiver` in
 * `:network`), which starts that process if needed: each applies its own side and wipes its own stores (decision 3).
 * Each process also brings its stores into line at its start, so that a change cut short is finished.
 */
object Profile {
    /** The action that has a process bring its stores into line with the switch. */
    const val ACTION_APPLY = "org.visadahyu.datapavan.profile.APPLY"

    /** The action that locks Advanced (its network part's receiver): any PanicKit trigger, and "Lock now". */
    const val ACTION_LOCK = "org.visadahyu.datapavan.profile.LOCK"

    /**
     * The action that tells Advanced's network part the audit's scan is in the main process's memory (W9, part 3): it
     * reads it then into its own copy, for tracker blocking's grades. It carries nothing of the scan.
     */
    const val ACTION_SCAN = "org.visadahyu.datapavan.profile.SCAN"

    /**
     * The action by which the audit's guided check asks Advanced's network part when it last asked Android for its counts (ADR 0025;
     * BH4): answered at once, as an ordered broadcast's result, and nothing else.
     */
    const val ACTION_COUNTED = "org.visadahyu.datapavan.profile.COUNTED"

    /** The audit's receiver, in the main process of both editions. */
    const val AUDIT_RECEIVER = "org.visadahyu.datapavan.ProfileReceiver"

    /** The network part's receiver, in Advanced's `:network` process. */
    const val NETWORK_RECEIVER = "org.visadahyu.datapavan.network.ProfileReceiver"

    /** The value [answer] stores: on for "Yes" and "I'm not sure", off for "No". */
    fun valueOf(answer: ProfileAnswer): ProfileValue = when (answer) {
        ProfileAnswer.YES, ProfileAnswer.UNSURE -> ProfileValue.ON
        ProfileAnswer.NO -> ProfileValue.OFF
    }

    /** Whether the profile holds for [value] in an edition: unasked is on in Advanced ([advanced]) and off in Basic. */
    fun effective(value: ProfileValue, advanced: Boolean): Boolean = when (value) {
        ProfileValue.ON -> true
        ProfileValue.OFF -> false
        ProfileValue.UNASKED -> advanced
    }

    /** The file's words: anything else, or no file, reads as unasked. */
    fun decode(bytes: ByteArray?): ProfileValue {
        val word = bytes?.toString(Charsets.US_ASCII)?.trim()
        return ProfileValue.entries.firstOrNull { it.word == word } ?: ProfileValue.UNASKED
    }

    fun encode(value: ProfileValue): ByteArray = value.word.toByteArray(Charsets.US_ASCII)

    /** Whether this is Datapavan Advanced, by its package: the only edition with the network part. */
    fun advanced(context: Context): Boolean = context.packageName.endsWith(".advanced")

    /** Whether this is Datapavan Basic for Google Play, by its package (`org.visadahyu.datapavan.lite`). */
    fun play(context: Context): Boolean = context.packageName.endsWith(".lite")

    /** The switch's file in this app's files, under its lock. */
    fun file(context: Context): LockedFile = LockedFile(
        File(context.noBackupFilesDir, Stores.PROFILE.name),
        File(context.noBackupFilesDir, Stores.PROFILE_LOCK.name),
        AtomicIo,
    )

    /** The switch's value as the disk holds it now. */
    fun value(context: Context): ProfileValue = decode(file(context).read())

    /** Whether the profile holds now, by the disk ([effective]). */
    fun on(context: Context): Boolean = effective(value(context), advanced(context)).also { live.value = it }

    /**
     * Whether the profile held at the last read in this process, for the screens to follow as it changes: decisions
     * always read [on], from the disk.
     */
    val state: StateFlow<Boolean> get() = live.asStateFlow()

    private val live = MutableStateFlow(false)

    /**
     * Stores the answer to the question ([valueOf]) and tells every process: the one call that part 2's onboarding and
     * part 3's question in Basic make.
     */
    fun answer(context: Context, answer: ProfileAnswer) = set(context, valueOf(answer) == ProfileValue.ON)

    /** Turns the switch on or off and tells every process, which brings its stores into line (decisions 3 and 4). */
    fun set(context: Context, on: Boolean) {
        file(context).write(encode(if (on) ProfileValue.ON else ProfileValue.OFF))
        live.value = on
        tellAll(context, ACTION_APPLY)
    }

    /** Sends [action] to each process's receiver that this edition has, by an explicit intent inside the package. */
    fun tellAll(context: Context, action: String, receivers: List<String> = listOf(AUDIT_RECEIVER, NETWORK_RECEIVER)) {
        for (name in receivers) tell(context, name, action)
    }

    /** Sends [action] to the receiver [name] of this package, if this edition has it. */
    // The app's own receivers, which an app always sees.
    @android.annotation.SuppressLint("QueryPermissionsNeeded")
    fun tell(context: Context, name: String, action: String) {
        val intent = Intent(action).setClassName(context, name).setPackage(context.packageName)
        if (context.packageManager.queryBroadcastReceivers(intent, 0).isEmpty()) return
        context.sendBroadcast(intent)
    }

    /** `AtomicFile` on the phone: a new file renamed onto the old, as Android's own stores write. */
    private val AtomicIo = object : LockedFile.Io {
        override fun read(file: File): ByteArray? = try {
            if (file.isFile || File(file.parentFile, file.name + ".bak").isFile) AtomicFile(file).readFully() else null
        } catch (e: IOException) {
            null
        }

        override fun write(file: File, bytes: ByteArray) {
            file.parentFile?.mkdirs()
            val atomic = AtomicFile(file)
            val out = atomic.startWrite()
            try {
                out.write(bytes)
                atomic.finishWrite(out)
            } catch (e: IOException) {
                atomic.failWrite(out)
                throw e
            }
        }

        override fun delete(file: File) = AtomicFile(file).delete()
    }

    /** For the network part's and the audit's files that are written the same way (the PanicKit pin). */
    val atomicIo: LockedFile.Io get() = AtomicIo
}
