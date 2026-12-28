package org.visadahyu.datapavan.ui

import org.visadahyu.datapavan.audit.RecordReading
import org.visadahyu.datapavan.safety.HostReading

/**
 * What the page beneath "If Datapavan is wrong" had read of the phone. Back from there it stands as it stood, for whoever came back to quote it, and
 * its line is where it was tapped: a page that begins its readings anew is short at first, and what comes then pushes the line off the screen. What
 * can have changed meanwhile is read again and takes the place of what is here. In the audit's memory alone, and no longer than the page: AuditApp
 * makes a new one for each.
 */
internal class Held {
    /** "Is this copy genuine?": where the files on this phone stand in the public record of releases. */
    var record: RecordReading? = null

    /** The same page: this process's signs, and whether the network part's answer was waited for. */
    var host: HostReading? = null
    var waited = false

    /** An app's page: the card on the last use of the microphone, cameras and clipboard. */
    var lastUse: LastUseShown? = null
}
