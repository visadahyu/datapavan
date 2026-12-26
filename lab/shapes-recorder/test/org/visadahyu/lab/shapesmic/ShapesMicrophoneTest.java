package org.visadahyu.lab.shapesmic;

import android.media.AudioRecord;

/** Two apps that are to record from the same moment ask for it at that moment, however long Android takes to make the two ready; and each one's log says when. */
public final class ShapesMicrophoneTest {
    private ShapesMicrophoneTest() {}

    public static void main(String[] args) throws InterruptedException {
        long moment = 6_000_000, start = System.nanoTime();
        ShapesMicrophone[] both = {new ShapesMicrophone(), new ShapesMicrophone()};
        for (ShapesMicrophone one : both) one.begin(new long[] {moment}, new long[] {300_000}, start);
        Thread.sleep(moment / 1000);
        for (ShapesMicrophone one : both) {
            String lines = String.join("\n", one.lines());
            if (!lines.matches("a\\t\\d+\\t\\d+\\no\\t\\d+\\t\\d+\\ni\\t\\d+\\t\\d+\\t0\\nc\\t\\d+\\t\\d+\\nn\\t\\d+\\t\\d+")) throw new AssertionError("its log: " + lines);
            long ready = Long.parseLong(lines.split("\t")[1]);
            if (ready > moment - 2_000_000) throw new AssertionError("ready " + (moment - ready) / 1000 + " ms before its moment");
        }
        for (long asked : AudioRecord.ASKED) {
            long late = (asked - start) / 1000 - moment;
            if (late < 0 || late > 200_000) throw new AssertionError("asked " + late / 1000 + " ms after its moment");
        }
        if (AudioRecord.ASKED.size() != 2) throw new AssertionError(AudioRecord.ASKED.size() + " asked");
    }
}
