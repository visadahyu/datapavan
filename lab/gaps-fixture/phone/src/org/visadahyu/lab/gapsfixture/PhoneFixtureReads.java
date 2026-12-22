package org.visadahyu.lab.gapsfixture;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.BaseColumns;
import android.provider.ContactsContract.RawContacts;
import android.provider.MediaStore;

/**
 * The reads of contacts and pictures on a lab phone: each asks its provider for the lab's own row alone, by the account and
 * by the file's name that lab/run-phone-attended.sh gave it, and for the row's id alone. The permission is asked and
 * recorded by Android as for any read; the owner's contacts and pictures are in no answer.
 */
final class PhoneFixtureReads {
    static final String ACCOUNT_TYPE = "org.visadahyu.lab";
    static final String ACCOUNT_NAME = "lab";
    static final String PICTURE = "gaps-lab-m6b.png";

    private PhoneFixtureReads() {}

    static void read(Context context, String kind) {
        boolean contacts = kind.equals("contacts");
        Uri uri = contacts ? RawContacts.CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String where = contacts ? RawContacts.ACCOUNT_TYPE + "=? AND " + RawContacts.ACCOUNT_NAME + "=? AND " + RawContacts.DELETED + "=0"
                : MediaStore.Images.Media.DISPLAY_NAME + "=?";
        String[] of = contacts ? new String[] {ACCOUNT_TYPE, ACCOUNT_NAME} : new String[] {PICTURE};
        try (Cursor rows = context.getContentResolver().query(uri, new String[] {BaseColumns._ID}, where, of, null)) {
            // More than one would not be the lab's one row: said, never counted.
            int count = rows == null ? 0 : rows.getCount();
            PhoneFixture.out("read kind=" + kind + " answer=read count=" + (count > 1 ? "more" : count) + " t=" + PhoneFixture.t());
        } catch (RuntimeException e) {
            PhoneFixture.out("read kind=" + kind + " answer=refused error=" + e.getClass().getSimpleName() + " t=" + PhoneFixture.t());
        }
    }
}
