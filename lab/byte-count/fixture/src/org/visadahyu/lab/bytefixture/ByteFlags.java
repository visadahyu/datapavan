package org.visadahyu.lab.bytefixture;

import android.os.Build;
import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Where the fixture may run: an emulator, and nowhere else. */
final class ByteFlags {
    private ByteFlags() {}

    static boolean allowed() {
        boolean hardware = Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish");
        return hardware && ("1".equals(property("ro.boot.qemu")) || "1".equals(property("ro.kernel.qemu")));
    }

    private static String property(String name) {
        try {
            Process getprop = new ProcessBuilder("/system/bin/getprop", name).redirectErrorStream(true).start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(getprop.getInputStream()))) {
                String line = reader.readLine();
                return line == null ? "" : line.trim();
            }
        } catch (Exception e) {
            return "";
        }
    }
}
