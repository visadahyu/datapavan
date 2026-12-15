package org.visadahyu.datapavan.audit

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import org.visadahyu.datapavan.safety.ScanShare

/**
 * Serves the tracker scan from the audit's memory to Advanced's network part while ADR 0047's profile keeps it off the
 * disk ([ScanShare]; W9, part 1, the audit's settled question 5). Not exported; it answers only this app's own UID. The
 * audit's process holds it bound for its life ([AuditProcess]), so that the network part's binding, which never
 * creates it, connects while the audit runs.
 */
class ScanService : Service() {
    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != ScanShare.ASK) return super.onTransact(code, data, reply, flags)
            if (getCallingUid() != Process.myUid()) return false
            // Asked one way and answered one way: never a synchronous call into this process, which Android may have
            // frozen (ScanShare.ASK).
            ScanShare.answer(data, SessionMemory.scan)
            return true
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
