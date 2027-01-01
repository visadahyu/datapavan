// What the check from a second phone (ADR 0071) has done in an isolated process (verifier/SecondPhoneService.kt): a stranger's
// pictures read, the codes in them joined, and, in a process apart from that one, the answer unpacked and checked. Descriptors,
// shared memory, bytes and numbers alone, so that a process which a picture or an answer subverted can hand the app nothing that it would build.
package org.visadahyu.datapavan.verifier;

import android.os.ParcelFileDescriptor;
import android.os.SharedMemory;

interface ISecondPhone {
    /** The digits of the question whose code is in the picture, in ASCII, or null with the reason's number in failure's one place. */
    byte[] readQuestion(in ParcelFileDescriptor picture, out int[] failure);

    /** Reads one code of an answer in the picture and keeps it with those read before: the numbers that PictureRead.decode reads. */
    int[] addPicture(in ParcelFileDescriptor picture);

    /** The memory through which a scan's frames come from now on, in the place of any before it. The app alone writes it, and never while addFrame runs. */
    void frames(in SharedMemory memory);

    /**
     * Reads the code in the frame that stands in that memory, its brightness alone: a byte a pixel, a row every stride bytes. The same numbers as addPicture's,
     * and the code is kept as one from a picture is.
     */
    int[] addFrame(int width, int height, int stride);

    /**
     * The codes read so far, for the app to hold unread for a page that Android may close, and to give to another process then; empty where there is
     * none.
     */
    byte[] kept();

    /** Reads the codes that another process's kept() gave: the numbers that PictureRead.decode reads, as after a picture. */
    int[] keep(in byte[] kept);

    /** The answer, once every code of it was read; null until then. */
    byte[] answer();

    /**
     * Checks an answer against the question of these digits, with this phone's lists (the data pack's files) and date: the record that
     * ResultRecord.decode reads. testAnswersCount is for the emulators' checks; only a debug build's process heeds it. recognises says whether the app can
     * remember the other phone at all, and known is the lasting key that it remembers for these digits, as RecordParts.decodeKey reads it, or null.
     */
    byte[] check(in byte[] answer, String digits, in byte[] roots, in byte[] withdrawn, in byte[] source, in byte[] apps,
        in byte[] signers, long now, boolean testAnswersCount, boolean recognises, in byte[] known);
}
