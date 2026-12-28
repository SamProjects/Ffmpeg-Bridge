// Copyright (c) 2026 SamProjects
// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
import com.haiwaidao.ffmpegbridge.AvBridge;
import java.io.File;
import java.io.IOException;

public class Smoke {
    public static void main(String[] args) throws Exception {
        File input = new File(args[0]);
        File output = new File(args[1]);
        System.out.println(AvBridge.version());
        if (AvBridge.durationUs(input) != 1000000L)
            throw new AssertionError("Unexpected input duration");
        AvBridge.remux(input, output);
        if (AvBridge.durationUs(output) != 1000000L)
            throw new AssertionError("Unexpected output duration");
        try {
            AvBridge.remux(input, output);
            throw new AssertionError("Existing output accepted");
        } catch (IOException expected) {
            System.out.println("Existing output protected");
        }
    }
}
