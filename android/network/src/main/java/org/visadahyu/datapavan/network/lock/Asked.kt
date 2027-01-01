package org.visadahyu.datapavan.network.lock

/**
 * What one guarded screen asked Android for (a file, a picture or a photo, each chosen on a screen of Android's own), and
 * what came back, by the rule of ADR 0047's profile ("As built" on the tasks, 2027-01-01): the lock closes as the screen
 * leaves for Android's, as at every leave, and only the ending of the app's tasks is put off ([atLeave]). Main thread only.
 *
 * - An answer waits here until the right code opened the lock ([take]); nothing says before that something was chosen.
 * - The screen's turning off, a PanicKit trigger and the profile turned on forget the request and the answer ([forget]), so
 *   that an answer that comes after one of them is refused. A wipe ends the screen, and this with it.
 * - A request is known by its [session]: the process that made it, and how often such a forgetting came before it
 *   ([forgotten]). Where Android ended that process, or the screen alone, and made the screen anew, an answer to a request of
 *   another session is dropped under the profile: the phone's screen turned off since, or nobody saw whether it did. The
 *   screen says so once the lock is open ([tellLost]).
 *
 * Without the profile an answer waits for the lock whatever came between, as it did before this.
 */
class Asked<C : Any>(private val session: () -> String = { thisSession() }) {
    /** The session of the request Android has not answered yet, or null while none is out; kept in the saved state. */
    var by: String? = null
        private set

    private var chosen: C? = null
    private var lost = false

    /** Whether this screen asked, answered or forgot anything since it was made: an older saved state then says nothing new. */
    private var known = false

    /** Whether the screen was not the one in front for a moment since it asked: Android's screen came over it. */
    private var covered = false

    /**
     * Whether the ending of the tasks was put off once for this screen: it is due at the next leave, whether or not the
     * right code was given meanwhile ([leave]), for as long as the screen lives.
     */
    var putOff = false
        private set

    /** Whether Android has not answered yet. */
    val out: Boolean get() = by != null

    /** Whether Android has not answered yet, or an answer waits for the code. */
    val open: Boolean get() = by != null || chosen != null

    /** The screen asks Android now, just before it starts Android's screen. */
    fun ask() {
        known = true
        by = session()
        covered = false
        chosen = null
        lost = false
    }

    /**
     * The screen was made anew, its saved state naming the session of the request ([by]). It was away from the front as
     * Android ended it or its process, its tasks still there: their ending is due.
     */
    fun restore(savedBy: String?) {
        if (known || savedBy == null) return
        known = true
        by = savedBy
        covered = true
        putOff = true
    }

    /** The ending of the tasks is put off: this screen left for Android's. */
    fun putOff() {
        putOff = true
    }

    /**
     * Android's answer: [choice], or null where nothing was chosen. Whether the choice was taken, to wait for the lock;
     * what comes with one that was not (a photo's file) is the caller's to let go of.
     */
    fun answered(choice: C?, profile: Boolean): Boolean {
        val asker = by
        known = true
        by = null
        if (choice == null) return false
        if (profile && asker != session()) {
            lost = asker != null
            return false
        }
        chosen = choice
        return true
    }

    /** What was chosen, once, and only while the lock is [open]. */
    fun take(open: Boolean): C? = if (open) chosen.also { chosen = null } else null

    /** Whether to say that what was chosen was dropped, once, and only while the lock is [open]. */
    fun tellLost(open: Boolean): Boolean = (open && lost).also { if (it) lost = false }

    /**
     * The screen became the one in front, or no longer is ([inFront]). In front again, no request is out: Android's answer
     * came before. Only again: in split screen, Android can say that the screen came to the front after the tap by which it did,
     * and that tap may have asked already.
     */
    fun front(inFront: Boolean) {
        if (!inFront) covered = true else if (covered) by = null
    }

    /** No request could be made. */
    fun failed() {
        by = null
    }

    /** The screen turned off, a PanicKit trigger, or the profile turned on: nothing asked or chosen before counts. */
    fun forget() {
        known = true
        by = null
        chosen = null
        lost = false
    }

    companion object {
        /** An id of this process alone, drawn at random and written nowhere but in a request's saved state. */
        private val THIS_PROCESS = java.util.UUID.randomUUID().toString()

        private var forgettings = 0

        /** The session now ([Asked]). */
        internal fun thisSession(): String = "$THIS_PROCESS-$forgettings"

        /** What was asked before counts no more, also for a screen that Android ended and may make anew: a new session. */
        fun forgotten() {
            forgettings++
        }
    }
}

/** A guarded screen that asks Android for something the user chooses on a screen of Android's own ([Asked]). */
interface AsksAndroid {
    val asked: Asked<*>

    /** [Asked.forget], with what belongs to the request: a photo's file and the camera's leave to write it. */
    fun forgetAsked()
}

/** Where a guarded screen stands as it leaves, as Android says it ([LockGate.stopped]), for [atLeave]. */
internal data class Place(
    /** A screen of another app stands on top of this screen's own task, as Android's does over the one that asked for it. */
    val covered: Boolean,
    /** Whether this screen's task is on the screen; null where Android does not say so (before Android 12L). */
    val shown: Boolean?,
    /** Whether the phone's screen is on. */
    val interactive: Boolean,
    /** A screen of the audit's is on top of one of the app's tasks ([LockGate.backInApp]). */
    val backInApp: Boolean,
)

/**
 * Whether a screen of another app stands over a page of [ownPackage] in the page's own task, whose top screen is one of the
 * package [top]. Android counts the page itself among its task's screens until it is [finishing], so that there always is a top
 * one: where Android names none, or an empty one, as it may of another app's, it is not the page.
 */
internal fun covered(top: String?, ownPackage: String, finishing: Boolean): Boolean = !finishing && top != ownPackage

/** What ends as a guarded screen leaves ([atLeave]). */
internal enum class AtLeave {
    /** Nothing: another guarded screen is still shown, or the lock was closed before and nothing is due. */
    NOTHING,

    /** Nothing yet: the screen left for the screen of Android's it asked for. */
    PUT_OFF,

    /** The network part's own screens: the user went back into the audit. */
    SCREENS,

    /** Every task of the app. */
    TASKS,
}

/**
 * What ends as the last guarded screen leaves under ADR 0047's profile; the lock has closed by then, whatever this says. The
 * ending is put off for one leave alone: this screen [asked] Android for something and has no answer, Android's screen covers
 * it in its own task, that task is the one on the screen, and the phone's screen is on. So Home, another app, the tile and
 * the screen's turning off end everything, also where Android's screen had not covered the page whole (the photo picker's
 * sheet), so that the page leaves only then.
 */
internal fun atLeave(asked: Boolean, place: Place): AtLeave = when {
    asked && place.covered && place.shown != false && place.interactive -> AtLeave.PUT_OFF
    place.backInApp -> AtLeave.SCREENS
    else -> AtLeave.TASKS
}

/**
 * One stop of a guarded screen, whole but for what only the phone can say: its [count] first, by which the lock closes as the
 * last one leaves ([closed] is run then), whatever the screen asked for; then, under ADR 0047's [profile], what ends by it
 * ([atLeave]). An ending once put off is due at the next leave, with the lock opened meanwhile or not. [asked] is this
 * screen's own, null where it asks for nothing; [others] are those of every screen of the process, this one's among them.
 */
internal fun leave(
    count: LockGate.Count,
    asked: Asked<*>?,
    others: List<Asked<*>>,
    changingConfigurations: Boolean,
    profile: Boolean,
    closed: () -> Unit,
    place: () -> Place,
): AtLeave {
    val counted = count.counting
    val closes = count.stop(changingConfigurations, atOnce = profile)
    if (closes) closed()
    if (!profile || !counted || changingConfigurations || !count.last) return AtLeave.NOTHING
    if (!closes && others.none { it.putOff }) return AtLeave.NOTHING
    return atLeave(asked?.out == true, place()).also { if (it == AtLeave.PUT_OFF) asked?.putOff() }
}
