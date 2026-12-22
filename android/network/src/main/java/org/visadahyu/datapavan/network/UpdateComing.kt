package org.visadahyu.datapavan.network

/**
 * Whether an update of Advanced is being installed, as Android tells it of every install's session while it is prepared
 * (`PackageInstaller.registerSessionCallback`, for which it asks no permission): so that the tunnel's routes are in halves by the
 * time the update ends this process ([TunnelRoutes]). A store makes its session, with the package's name, before it downloads.
 *
 * [nameOf] is asked for a session's package, null where Android does not say it: another app's, from Android 11 on, or one whose
 * installer named none, as `adb install` does not, before it is committed. No session of another app is kept but by its number,
 * so that its name is asked once. [clock] is the time since boot. Main thread only.
 */
internal class UpdateComing(private val own: String, private val nameOf: (Int) -> String?, private val clock: () -> Long) {
    private val others = HashSet<Int>()
    private var session: Int? = null
    private var lastSign = 0L

    /** Whether Android said something of an update in the last hour ([TunnelRoutes.MOST_MS]), and not that it is over. */
    val coming: Boolean get() = session != null && clock() - lastSign < TunnelRoutes.MOST_MS

    /** Android said something of the session [id]: whether it is an update of Advanced. */
    fun sign(id: Int): Boolean {
        if (id in others) return false
        if (id != session) {
            val name = nameOf(id) ?: return false
            if (name != own) {
                others += id
                return false
            }
            session = id
        }
        lastSign = clock()
        return true
    }

    /** The session [id] is over: given up, or installed, which this process sees of another app's alone. */
    fun finished(id: Int) {
        others -= id
        if (id == session) session = null
    }

    companion object {
        /** From this share of a session's progress on Android itself installs it: a session with no name until then may have one. */
        const val INSTALLING = 0.8f
    }
}
