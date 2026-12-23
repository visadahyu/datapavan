package org.visadahyu.datapavan.network

/**
 * Whether an update of Advanced is being installed, as Android tells every app of the sessions in which packages are installed, from
 * 13 on of those whose package it can see (`PackageInstaller.registerSessionCallback`, for which it asks no permission): so that
 * the tunnel's routes are in halves by the time the update ends this process ([TunnelRoutes]).
 *
 * **Whose session counts.** Any app may make a session that names any package, and halves let the network beneath reach the apps in
 * the VPN: so only one of an installer that could update Advanced without another's leave, or that installed it ([trusted]).
 *
 * **From when.** From when the session is first opened: nothing is written into one, and none is committed, before that, so that a
 * store's that waits for Wi-Fi costs nothing. Not from the commit, though Android tells of that too: it waits for no answer, so
 * nothing says that the setup would end before the package is replaced.
 *
 * **For how long.** An hour a day, all sessions together ([TunnelRoutes.MOST_MS], [DAY_MS]), by the time since boot ([clock]), counted
 * from the first word of one: one that goes on, or is made anew, begins no other hour.
 *
 * [told] is asked for a session, null where Android does not say its package: another app's, from Android 11 on, or one whose
 * installer named none, as `adb install` does not, before it is committed. No session of another app is kept but by its number, so
 * that it is asked once. Main thread only.
 */
internal class UpdateComing(private val told: (Int) -> Session?, private val clock: () -> Long) {
    /** What Android says of a session: whether it is of Advanced, and whether its installer is [trusted]. */
    data class Session(val own: Boolean, val trusted: Boolean)

    private val others = HashSet<Int>()
    private val ours = HashSet<Int>()

    /** Since when sessions of ours go on, null for none; the day that began with the first, and what of its hour is spent. */
    private var since: Long? = null
    private var day: Long? = null
    private var spent = 0L

    /** For how long yet an update counts as coming; 0 for none. */
    val left: Long get() = since?.let { (TunnelRoutes.MOST_MS - spent - (clock() - it)).coerceAtLeast(0) } ?: 0

    /** Android said something of the session [id], which is [opened], as far as that says: whether an update is coming. */
    fun sign(id: Int, opened: Boolean): Boolean {
        if (id in others) return false
        if (id !in ours) {
            val session = told(id) ?: return false
            if (!session.own || !session.trusted) {
                others += id
                return false
            }
            if (!opened) return false
            ours += id
            val now = clock()
            if (day.let { it == null || now - it >= DAY_MS }) {
                day = now
                spent = 0
                since = now
            } else if (since == null) {
                since = now
            }
        }
        return left > 0
    }

    /** The session [id] is over: given up, or installed, which this process sees of another app's alone. */
    fun finished(id: Int) {
        others -= id
        if (!ours.remove(id) || ours.isNotEmpty()) return
        since?.let { spent += clock() - it }
        since = null
    }

    companion object {
        const val DAY_MS = 24 * 60 * 60_000L

        /**
         * Whether [installer], a session's, may update Advanced: the one that installed it ([ofRecord]), or one that holds the
         * permission to install packages, as Google Play and Android's own installer do ([installs]). Android lets no app without
         * that permission give another's name (`PackageInstallerService.createSessionInternal`, read in 10, 12, 14 and 16).
         */
        fun trusted(installer: String?, ofRecord: String?, installs: (String) -> Boolean): Boolean =
            installer != null && (installer == ofRecord || installs(installer))
    }
}
