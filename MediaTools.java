// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
package com.haiwaidao.ffmpegbridge;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Runs each command in its own process. Pass ApplicationInfo.nativeLibraryDir. */
public final class MediaTools {
    private final File directory;
    private final AtomicLong ids = new AtomicLong();
    private final ConcurrentMap<Long, Session> active = new ConcurrentHashMap<>();

    public MediaTools(File directory) {
        this.directory = Objects.requireNonNull(directory);
    }

    public Collection<Session> sessions() {
        return new ArrayList<>(active.values());
    }

    public Session ffmpeg(String... args) throws IOException {
        return start(false, null, args);
    }

    public Session ffprobe(String... args) throws IOException {
        return start(true, null, args);
    }

    public String mediaInfo(String input) throws IOException, InterruptedException {
        Session probe = ffprobe("-v", "error", "-show_format", "-show_streams",
                "-show_chapters", "-of", "json", "-i", input);
        ByteArrayOutputStream json = new ByteArrayOutputStream();
        try {
            probe.input().close();
            byte[] buffer = new byte[16384];
            int count;
            while ((count = probe.output().read(buffer)) != -1)
                json.write(buffer, 0, count);
            if (probe.await() != 0)
                throw new IOException(probe.log());
            return json.toString("UTF-8");
        } finally {
            probe.cancel();
        }
    }

    /** Caller retains ownership of both streams. Run on a worker thread. */
    public int transfer(InputStream source, OutputStream destination, String... args)
            throws IOException, InterruptedException {
        Session job = ffmpeg(args);
        FutureTask<Void> writer = new FutureTask<>(() -> {
            try (OutputStream stdin = job.input()) {
                copy(source, stdin);
            } catch (IOException failure) {
                job.cancel();
                throw failure;
            }
            return null;
        });
        Thread thread = new Thread(writer, "avbridge-input-" + job.id);
        thread.start();
        try (InputStream stdout = job.output()) {
            copy(stdout, destination);
            int code = job.await();
            if (code == 0)
                writer.get();
            return code;
        } catch (ExecutionException failure) {
            throw new IOException(failure.getCause());
        } finally {
            writer.cancel(true);
            job.cancel();
        }
    }

    private static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[32768];
        int count;
        while ((count = input.read(buffer)) != -1)
            output.write(buffer, 0, count);
    }

    public Session start(boolean probe, Consumer<String> listener, String... args)
            throws IOException {
        File binary = new File(directory, probe ? "libavprobe.so" : "libavcommand.so");
        List<String> command = new ArrayList<>();
        command.add(binary.getAbsolutePath());
        if (!probe)
            Collections.addAll(command, "-nostdin", "-nostats", "-progress", "pipe:2");
        Collections.addAll(command, args);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().put("LD_LIBRARY_PATH", directory.getAbsolutePath());
        Session session = new Session(builder.start(), listener);
        active.put(session.id, session);
        new Thread(session::monitor, "avbridge-" + session.id).start();
        return session;
    }

    public final class Session {
        public final long id = ids.incrementAndGet();
        private final Process process;
        private final Consumer<String> listener;
        private final StringBuilder logs = new StringBuilder();
        private final CompletableFuture<Integer> completion = new CompletableFuture<>();
        private volatile long positionUs = -1;

        private Session(Process process, Consumer<String> listener) {
            this.process = process;
            this.listener = listener;
        }

        public OutputStream input() { return process.getOutputStream(); }
        public InputStream output() { return process.getInputStream(); }
        public long positionUs() { return positionUs; }
        public synchronized String log() { return logs.toString(); }
        public void cancel() { process.destroy(); }
        public CompletionStage<Integer> completion() { return completion.thenApply(code -> code); }

        public int awaitOrCancel(long timeout, TimeUnit unit)
                throws IOException, InterruptedException, TimeoutException {
            try {
                return completion.get(timeout, unit);
            } catch (TimeoutException expired) {
                cancel();
                throw expired;
            } catch (ExecutionException error) {
                throw new IOException(error.getCause());
            }
        }

        public int await() throws IOException, InterruptedException {
            try {
                return completion.get();
            } catch (ExecutionException error) {
                throw new IOException(error.getCause());
            }
        }

        private void record(String line) {
            synchronized (this) {
                logs.append(line).append('\n');
                if (logs.length() > 65536)
                    logs.delete(0, logs.length() - 65536);
            }
            if (line.startsWith("out_time_us=")) {
                try {
                    positionUs = Long.parseLong(line.substring("out_time_us=".length()));
                } catch (NumberFormatException ignored) {
                    // FFmpeg reports N/A before the first packet.
                }
            }
            if (listener != null)
                listener.accept(line);
        }

        private void monitor() {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null)
                    record(line);
                int code = process.waitFor();
                active.remove(id);
                completion.complete(code);
            } catch (Exception error) {
                cancel();
                active.remove(id);
                completion.completeExceptionally(error);
            }
        }
    }
}
