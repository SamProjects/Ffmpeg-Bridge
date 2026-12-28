// Copyright (c) 2026 SamProjects
// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
import com.haiwaidao.ffmpegbridge.MediaTools;
import java.io.*;
import java.util.concurrent.*;

public class Commands {
    public static void main(String[] args) throws Exception {
        MediaTools tools = new MediaTools(new File(args[0]));
        String file = args[1];
        MediaTools.Session encode = tools.ffmpeg("-y", "-f", "lavfi", "-i",
                "testsrc2=size=64x64:duration=1", "-f", "lavfi", "-i", "sine=d=1",
                "-c:v", "mpeg4", "-c:a", "aac", file);
        if (encode.await() != 0 || encode.positionUs() <= 0)
            throw new AssertionError(encode.log());
        String json = tools.mediaInfo(file);
        if (!json.contains("mpeg4") || !json.contains("aac"))
            throw new AssertionError(json);
        MediaTools.Session stream = tools.ffmpeg("-f", "s16le", "-ar", "8000",
                "-i", "pipe:0", "-f", "s16le", "pipe:1");
        stream.input().write(new byte[800]);
        stream.input().close();
        int bytes = 0;
        while (stream.output().read() >= 0)
            bytes++;
        if (stream.await() != 0 || bytes != 800)
            throw new AssertionError(stream.log());
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        int code = tools.transfer(new ByteArrayInputStream(new byte[1048576]), result,
                "-f", "s16le", "-ar", "8000", "-i", "pipe:0", "-f", "s16le", "pipe:1");
        if (code != 0 || result.size() != 1048576)
            throw new AssertionError("Duplex transfer failed");
        MediaTools.Session infinite = tools.ffmpeg("-re", "-f", "lavfi", "-i",
                "sine", "-f", "null", "-");
        if (tools.sessions().isEmpty())
            throw new AssertionError();
        try {
            infinite.awaitOrCancel(100, TimeUnit.MILLISECONDS);
            throw new AssertionError("Missing timeout");
        } catch (TimeoutException expected) {
            System.out.println("Timeout triggered");
        }
        try {
            if (infinite.completion().toCompletableFuture().get(5, TimeUnit.SECONDS) == 0)
                throw new AssertionError();
        } catch (ExecutionException error) {
            if (!(error.getCause() instanceof IOException))
                throw error;
        }
        if (!tools.sessions().isEmpty())
            throw new AssertionError();
        System.out.println("Encode, progress, JSON, pipes and cancellation passed");
    }
}
