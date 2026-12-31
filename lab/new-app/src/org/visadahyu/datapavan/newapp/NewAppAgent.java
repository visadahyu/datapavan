package org.visadahyu.datapavan.newapp;

import android.app.backup.BackupAgent;
import android.app.backup.BackupDataInput;
import android.app.backup.BackupDataOutput;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.IOException;

/** Android runs an app's own code to give it back what a backup kept, as after an installation on a new phone. */
public class NewAppAgent extends BackupAgent {
    @Override
    public void onCreate() {
        Log.i(NewAppApp.TAG, "agent started");
    }

    @Override
    public void onBackup(ParcelFileDescriptor before, BackupDataOutput out, ParcelFileDescriptor after) throws IOException {
        byte[] one = {1};
        out.writeEntityHeader("one", one.length);
        out.writeEntityData(one, one.length);
        Log.i(NewAppApp.TAG, "backed up");
    }

    @Override
    public void onRestore(BackupDataInput in, int version, ParcelFileDescriptor after) throws IOException {
        while (in.readNextHeader()) in.skipEntityData();
        Log.i(NewAppApp.TAG, "restored");
    }
}
