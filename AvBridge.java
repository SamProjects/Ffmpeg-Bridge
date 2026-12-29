// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
package com.haiwaidao.ffmpegbridge;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class AvBridge {
    static {
        System.loadLibrary("avbridge");
    }

    private AvBridge() {}

    private static byte[] path(File file) throws IOException {
        return (file.getCanonicalPath() + "\0").getBytes(StandardCharsets.UTF_8);
    }

    public static String version() {
        return nativeVersion();
    }

    /** Returns duration in microseconds, or -1 when unknown. */
    public static long durationUs(File input) throws IOException {
        return process(path(input), null);
    }

    /** Copies all streams into a new local file. The suffix selects the container. */
    public static void remux(File input, File output) throws IOException {
        File destination = output.getCanonicalFile();
        String name = destination.getName();
        int dot = name.lastIndexOf('.');
        if (dot < 0 || destination.exists()) {
            throw new IOException("Specify a new file with a container suffix");
        }
        File staged = File.createTempFile("avbridge-", name.substring(dot), destination.getParentFile());
        try {
            process(path(input), path(staged));
            if (destination.exists() || !staged.renameTo(destination)) {
                throw new IOException("Could not publish the remuxed file");
            }
        } finally {
            staged.delete();
        }
    }

    private static native String nativeVersion();
    private static native long process(byte[] input, byte[] output) throws IOException;
}
