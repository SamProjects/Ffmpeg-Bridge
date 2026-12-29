// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
package com.haiwaidao.ffmpegbridge;

import java.io.IOException;
import java.util.Comparator;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/** Bounded queue for commands that write media to files. */
public final class CommandQueue implements AutoCloseable {
    private final MediaTools tools;
    private final int parallelism;
    private final int pendingLimit;
    private final PriorityQueue<Job> pending = new PriorityQueue<>(
            Comparator.<Job>comparingInt(job -> job.priority).reversed()
                    .thenComparingLong(job -> job.sequence));
    private int running;
    private long sequence;
    private boolean closed;

    public CommandQueue(MediaTools tools, int parallelism, int pendingLimit) {
        this.tools = Objects.requireNonNull(tools);
        if (parallelism < 1 || pendingLimit < 1)
            throw new IllegalArgumentException("Limits must be positive");
        this.parallelism = parallelism;
        this.pendingLimit = pendingLimit;
    }

    public synchronized Job submit(int priority, Consumer<String> logs, String... arguments) {
        if (closed || pending.size() >= pendingLimit)
            throw new RejectedExecutionException("Command queue closed or full");
        Job job = new Job(priority, sequence++, logs, arguments.clone());
        pending.add(job);
        dispatch();
        return job;
    }

    private void dispatch() {
        while (!closed && running < parallelism && !pending.isEmpty()) {
            Job job = pending.remove();
            running++;
            new Thread(job::execute, "avbridge-queue-" + job.sequence).start();
        }
    }

    @Override public void close() {
        Job[] abandoned;
        synchronized (this) {
            closed = true;
            abandoned = pending.toArray(new Job[0]);
            pending.clear();
        }
        for (Job job : abandoned)
            job.cancel();
    }

    public final class Job {
        private final int priority;
        private final long sequence;
        private final Consumer<String> logs;
        private final String[] arguments;
        private final CompletableFuture<Integer> result = new CompletableFuture<>();
        private MediaTools.Session session;
        private boolean cancelled;

        private Job(int priority, long sequence, Consumer<String> logs, String[] arguments) {
            this.priority = priority;
            this.sequence = sequence;
            this.logs = logs;
            this.arguments = arguments;
        }

        public CompletionStage<Integer> completion() {
            return result.thenApply(code -> code);
        }

        public void cancel() {
            synchronized (CommandQueue.this) {
                cancelled = true;
                pending.remove(this);
                if (session != null)
                    session.cancel();
            }
            result.cancel(false);
        }

        private void execute() {
            try {
                synchronized (CommandQueue.this) {
                    if (cancelled)
                        return;
                }
                MediaTools.Session started = tools.start(false, logs, arguments);
                synchronized (CommandQueue.this) {
                    session = started;
                    if (cancelled)
                        started.cancel();
                }
                started.input().close();
                try (java.io.InputStream output = started.output()) {
                    byte[] buffer = new byte[8192];
                    while (output.read(buffer) != -1) {
                        // File jobs expose diagnostics through the log callback.
                    }
                }
                result.complete(started.await());
            } catch (IOException | RuntimeException error) {
                result.completeExceptionally(error);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                result.completeExceptionally(error);
            } finally {
                synchronized (CommandQueue.this) {
                    if (session != null)
                        session.cancel();
                    running--;
                    dispatch();
                }
            }
        }
    }
}
