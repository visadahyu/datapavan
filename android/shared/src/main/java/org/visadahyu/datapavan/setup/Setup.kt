package org.visadahyu.datapavan.setup

import android.content.Context
import java.io.File
import org.visadahyu.datapavan.safety.LockedFile
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores

/** The steps of Advanced's onboarding (W9, part 2), in their order; [SetupProgress.seen] names them by [word]. */
enum class SetupStep(val word: String) {
    /** What Advanced does, and what others can see (ADR 0041, decision 1). */
    WHAT("what"),

    /** ADR 0047's question and ADR 0046 (a)'s summary, on one screen. */
    PROFILE("profile"),

    /** How long the log keeps flows (ADR 0040, decision 2); not shown under the profile. */
    RETENTION("retention"),

    /** The tool found, and its guide (ADR 0041, decision 8), before the start: never take the VPN slot behind a tool's back. */
    TOOL("tool"),

    /** Starting the network part, with the notifications' ask. */
    START("start"),
}

/** ADR 0046 (a)'s summary notification as the user answered: never posted while [UNASKED]. */
enum class SummaryChoice(internal val word: String) { UNASKED("unasked"), ON("on"), OFF("off") }

/**
 * Where Advanced's onboarding stands (W9, part 2): the steps passed, and the summary's answer. The questions' own answers
 * live where they always do (the profile's file, the log's retention); this holds only what has no other home. The
 * onboarding is [done] once its last step is passed, which the audit's launcher reads to open it at Advanced's first
 * start.
 */
data class SetupProgress(val seen: Set<SetupStep>, val summary: SummaryChoice) {
    val done: Boolean get() = SetupStep.START in seen

    companion object {
        val NEW = SetupProgress(emptySet(), SummaryChoice.UNASKED)

        /** The file's lines: `seen=what,profile,...` and `summary=on|off|unasked`; anything else reads as not seen. */
        fun decode(bytes: ByteArray?): SetupProgress {
            val lines = bytes?.toString(Charsets.US_ASCII)?.lineSequence()?.map { it.trim() }?.toList().orEmpty()
            fun value(key: String) = lines.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')
            val seen = value("seen")?.split(',')?.mapNotNull { word -> SetupStep.entries.firstOrNull { it.word == word } }?.toSet().orEmpty()
            val summary = SummaryChoice.entries.firstOrNull { it.word == value("summary") } ?: SummaryChoice.UNASKED
            return SetupProgress(seen, summary)
        }

        fun encode(progress: SetupProgress): ByteArray =
            ("seen=" + SetupStep.entries.filter { it in progress.seen }.joinToString(",") { it.word } + "\n" +
                "summary=" + progress.summary.word + "\n").toByteArray(Charsets.US_ASCII)
    }
}

/**
 * Advanced's onboarding's file, `noBackupFilesDir/setup` (W9, part 2), under a lock beside it as ADR 0047's switch is:
 * written by the network part, read by the audit's launcher too, which Android's preferences are not safe for across
 * processes. It holds which steps were passed and the summary's answer, nothing about what apps did. The profile keeps it
 * and the full wipe deletes it (ADR 0047 decision 7 keeps only the switch, the appearance, the language, the data packs,
 * the code and the pin), so that onboarding runs again after a wipe, behind the code the wipe keeps.
 */
object Setup {
    fun file(context: Context): LockedFile = LockedFile(
        File(context.noBackupFilesDir, Stores.SETUP.name),
        File(context.noBackupFilesDir, Stores.SETUP_LOCK.name),
        Profile.atomicIo,
    )

    fun read(context: Context): SetupProgress = SetupProgress.decode(file(context).read())

    /** Whether onboarding has run to its end: the audit's launcher opens it at Advanced's start until then. */
    fun done(context: Context): Boolean = read(context).done

    /** Changes the progress under one lock. */
    fun update(context: Context, change: (SetupProgress) -> SetupProgress) {
        file(context).update { bytes -> SetupProgress.encode(change(SetupProgress.decode(bytes))) }
    }

    /** The network part's onboarding screen, by class name: the audit opens it as it opens the network screen. */
    const val ONBOARDING_CLASS = "org.visadahyu.datapavan.network.setup.SetupActivity"

    /** Opens the checklist rather than onboarding's next step. */
    const val EXTRA_CHECKLIST = "checklist"

    /** "Set up again": the steps from the first, with the answers as they are. */
    const val EXTRA_AGAIN = "again"
}
