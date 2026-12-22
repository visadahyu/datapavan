package org.visadahyu.datapavan.network.owner

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import androidx.core.content.edit
import java.net.InetSocketAddress
import org.visadahyu.datapavan.network.Frozen
import org.visadahyu.datapavan.network.SealedSettings
import org.visadahyu.datapavan.network.TunnelState
import org.visadahyu.datapavan.safety.Stores

/**
 * The one place that asks Android whose a connection is (`ConnectivityManager.getConnectionOwnerUid`), so that every
 * question is counted ([OwnerQuestions]): the engine's for each flow, the check of the tool's port and the search for the
 * tool. Debug builds keep the count and read whether this phone's Android loses a descriptor at each question
 * ([OwnerLeak]), for their dump and the measurement (lab/owner-descriptors); a release build only asks, as before.
 */
internal object Owners {
    private const val COUNT_BOOT = "owner_questions_boot"
    private const val COUNT = "owner_questions"
    private const val LEAK = "owner_leak"
    private const val LEAK_WHY = "owner_leak_why"
    private const val LEAK_OF = "owner_leak_of"

    @Volatile
    private var questions: OwnerQuestions? = null

    /** What was read of this phone's code, for the debug dump; null until [begin]'s thread has it. */
    @Volatile
    var leak: OwnerLeak.Found? = null
        private set

    /** Debug builds: from now on questions are counted, and the phone's code is read where this build of it was not. */
    fun begin(context: Context) {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 || questions != null) return
        val app = context.applicationContext
        questions = OwnerQuestions(Kept(app))
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            leak = read(app)
        }, "owner-leak").start()
    }

    /** The UID Android names for the connection; -1 for none. Throws as Android does. */
    fun uid(connectivity: ConnectivityManager, protocol: Int, local: InetSocketAddress, remote: InetSocketAddress): Int =
        counted(questions) { connectivity.getConnectionOwnerUid(protocol, local, remote) }

    /**
     * Asks and counts it, whatever the answer. One Android refused is not counted: this app not being the VPN, it threw
     * before Android opened anything.
     */
    internal fun counted(questions: OwnerQuestions?, ask: () -> Int): Int = ask().also { questions?.asked() }

    /** The questions since the system process started and this process's, for the debug dump: `-` where not known. */
    fun said(): String = questions?.let { "since-start ${it.sinceStart() ?: "-"} here ${it.sinceProcess}" } ?: "since-start - here -"

    /** This phone's reading: kept once for each build of its system and each version of the rule, else read now. */
    private fun read(context: Context): OwnerLeak.Found {
        val settings = SealedSettings.of(context)
        val section = settings.section(Stores.NETWORK_STATE)
        val of = "${OwnerLeak.VERSION} ${Build.FINGERPRINT}"
        if (section.getString(LEAK_OF, null) == of) {
            val kept = OwnerLeak.Reading.entries.firstOrNull { it.name == section.getString(LEAK, null) }
            if (kept != null) return OwnerLeak.Found(kept, section.getString(LEAK_WHY, null).orEmpty())
        }
        val found = OwnerLeak.ofPhone()
        if (!Frozen.on) {
            settings.afterOpen {
                section.edit {
                    putString(LEAK, found.reading.name)
                    putString(LEAK_WHY, found.why)
                    putString(LEAK_OF, of)
                }
            }
        }
        return found
    }

    /** The count in the sealed settings' section of Android's own state ([TunnelState]). */
    private class Kept(private val context: Context) : OwnerQuestions.Store {
        private val settings = SealedSettings.of(context)
        private val section get() = settings.section(Stores.NETWORK_STATE)
        override val boot: Int by lazy { TunnelState.boot(context) }
        // While a tunnel runs on after a wipe (Frozen) nothing is written: a count left behind would tell of it.
        override val opened: Boolean get() = settings.state == SealedSettings.State.OPEN && !Frozen.on
        override fun read(): OwnerQuestions.Kept? =
            if (section.contains(COUNT)) OwnerQuestions.Kept(section.getInt(COUNT_BOOT, -1), section.getLong(COUNT, 0)) else null

        override fun write(kept: OwnerQuestions.Kept) = section.edit {
            putInt(COUNT_BOOT, kept.boot)
            putLong(COUNT, kept.upTo)
        }
    }
}
