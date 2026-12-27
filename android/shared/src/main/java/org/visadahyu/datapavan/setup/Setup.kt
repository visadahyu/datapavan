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
 * Where Advanced's onboarding stands (W9, part 2): the steps passed, and the answers on what shows outside the app: the summary's, and
 * each a yes of its own, off until given and never kept under ADR 0047's profile, [sensors], whether the summary says for how long the
 * microphone and the cameras were in use, [events], whether a notice counts their uses (ADR 0060, decision 3), and [marks], whether that notice
 * counts the days marked in what apps sent (ADR 0046, decision 4). The questions' own
 * answers live where they always do (the profile's file, the log's retention); this holds only what has no other home. The
 * onboarding is [done] once its last step is passed, which the audit's launcher reads to open it at Advanced's first
 * start, and which N5's hold of an unattended start reads (ADR 0047, decision 7). "Set up again" replays the steps in
 * [again], the steps passed in the replay, apart from [seen], so that a replay the user leaves before its start step
 * holds nothing (W9 parts 3 and 3b's review, the engine's minor 1); null while no replay runs.
 */
data class SetupProgress(
    val seen: Set<SetupStep>,
    val summary: SummaryChoice,
    val again: Set<SetupStep>? = null,
    val sensors: Boolean = false,
    val events: Boolean = false,
    val marks: Boolean = false,
) {
    val done: Boolean get() = SetupStep.START in seen

    /** What the profile keeps of it once it is turned on: no yes on the sensors nor on the marks, so that turning it off shows nothing by itself. */
    fun underProfile(): SetupProgress = copy(sensors = false, events = false, marks = false)

    /**
     * The progress once a wipe's share in the network part ran, of every kind (N5; the review's E2): the start step
     * unpassed, so that the next start the user did not make holds every app, also after a forgotten code without the
     * profile, whose wipe keeps the file, and after a whole wipe whose sweep has not run yet. No replay goes on. The
     * steps before it stay passed, so that onboarding opens at its start step; no marker of the wipe is written.
     */
    fun wiped(): SetupProgress = copy(seen = seen - SetupStep.START, again = null)

    companion object {
        val NEW = SetupProgress(emptySet(), SummaryChoice.UNASKED)

        /**
         * The file's lines: `seen=what,profile,...`, `summary=on|off|unasked`; once said yes to, `sensors=on`, `events=on` and `marks=on`; and, while
         * a replay runs, `again=...`. Anything else reads as not seen, and as no yes.
         */
        fun decode(bytes: ByteArray?): SetupProgress {
            val lines = bytes?.toString(Charsets.US_ASCII)?.lineSequence()?.map { it.trim() }?.toList().orEmpty()
            fun value(key: String) = lines.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')
            fun steps(text: String?) = text?.split(',')?.mapNotNull { word -> SetupStep.entries.firstOrNull { it.word == word } }?.toSet()
            val summary = SummaryChoice.entries.firstOrNull { it.word == value("summary") } ?: SummaryChoice.UNASKED
            return SetupProgress(steps(value("seen")).orEmpty(), summary, steps(value("again")), value("sensors") == "on", value("events") == "on", value("marks") == "on")
        }

        fun encode(progress: SetupProgress): ByteArray {
            fun steps(set: Set<SetupStep>) = SetupStep.entries.filter { it in set }.joinToString(",") { it.word }
            return (
                "seen=" + steps(progress.seen) + "\n" +
                    "summary=" + progress.summary.word + "\n" +
                    (if (progress.sensors) "sensors=on\n" else "") +
                    (if (progress.events) "events=on\n" else "") +
                    (if (progress.marks) "marks=on\n" else "") +
                    progress.again?.let { "again=" + steps(it) + "\n" }.orEmpty()
                ).toByteArray(Charsets.US_ASCII)
        }
    }
}

/**
 * Advanced's onboarding's file, `noBackupFilesDir/setup` (W9, part 2), under a lock beside it as ADR 0047's switch is:
 * written by the network part, read by the audit's launcher too, which Android's preferences are not safe for across
 * processes. It holds which steps were passed and the answers on what shows outside the app, nothing about what apps did. The profile keeps it
 * and the full wipe deletes it (ADR 0047 decision 7 keeps only the switch, the appearance, the language, the data packs,
 * the code and the pin), so that onboarding runs again after a wipe, behind the code the wipe keeps; every wipe's share
 * in the network part takes its start step back first ([wiped]), the forgotten code's without the profile included,
 * which keeps the file.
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

    /** A wipe's share in the network part ([SetupProgress.wiped]): the file changed where it is there, none made. */
    fun wiped(context: Context) = wiped(file(context))

    fun wiped(file: LockedFile) = file.update { bytes -> bytes?.let { SetupProgress.encode(SetupProgress.decode(it).wiped()) } }

    /** The network part's onboarding screen, by class name: the audit opens it as it opens the network screen. */
    const val ONBOARDING_CLASS = "org.visadahyu.datapavan.network.setup.SetupActivity"

    /** Opens the checklist rather than onboarding's next step. */
    const val EXTRA_CHECKLIST = "checklist"

    /** "Set up again": the steps from the first, with the answers as they are. */
    const val EXTRA_AGAIN = "again"
}
