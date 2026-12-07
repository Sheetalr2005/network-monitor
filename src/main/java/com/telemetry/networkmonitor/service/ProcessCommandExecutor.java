package com.telemetry.networkmonitor.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link SystemCommandExecutor} backed by {@link ProcessBuilder} with reliable bounded timeouts
 * and asynchronous stream draining so hanging child processes cannot block the caller indefinitely.
 */
@Component
public class ProcessCommandExecutor implements SystemCommandExecutor {

    private static final Logger log = LoggerFactory.getLogger(ProcessCommandExecutor.class);

    static final long MAX_TIMEOUT_MS = 30_000L;
    private static final long STREAM_CLEANUP_JOIN_MS = 500L;

    @Override
    public CommandResult execute(List<String> command) {
        return execute(command, DEFAULT_TIMEOUT_MS);
    }

    @Override
    public CommandResult execute(List<String> command, long timeoutMs) {
        if (command == null || command.isEmpty()) {
            return new CommandResult(false, -1, "");
        }

        long effectiveTimeoutMs = normalizeTimeoutMs(timeoutMs);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);

        Process process = null;
        Thread readerThread = null;
        AtomicReference<String> capturedOutput = new AtomicReference<>("");

        try {
            process = builder.start();
            final Process startedProcess = process;
            readerThread = new Thread(
                    () -> capturedOutput.set(readStreamSafely(startedProcess.getInputStream())),
                    "cmd-stdout-reader");
            readerThread.setDaemon(true);
            readerThread.start();

            boolean finished = process.waitFor(effectiveTimeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                log.warn("Command timed out after {} ms: {}", effectiveTimeoutMs, command.get(0));
                cleanupTimedOutProcess(process, readerThread);
                return new CommandResult(false, -1, capturedOutput.get());
            }

            readerThread.join(STREAM_CLEANUP_JOIN_MS);
            int exitCode = process.exitValue();
            return new CommandResult(exitCode == 0, exitCode, capturedOutput.get());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            cleanupTimedOutProcess(process, readerThread);
            return new CommandResult(false, -1, capturedOutput.get());
        } catch (IOException ex) {
            log.debug("Command execution failed for {}: {}", command.get(0), ex.getMessage());
            return new CommandResult(false, -1, "");
        }
    }

    private long normalizeTimeoutMs(long timeoutMs) {
        if (timeoutMs <= 0L) {
            return DEFAULT_TIMEOUT_MS;
        }
        return Math.min(timeoutMs, MAX_TIMEOUT_MS);
    }

    private void cleanupTimedOutProcess(Process process, Thread readerThread) {
        if (process != null) {
            process.destroyForcibly();
            try {
                process.getInputStream().close();
            } catch (IOException ignored) {
                // Best-effort stream closure to unblock reader thread.
            }
            try {
                process.waitFor(STREAM_CLEANUP_JOIN_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        if (readerThread != null) {
            readerThread.interrupt();
            try {
                readerThread.join(STREAM_CLEANUP_JOIN_MS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private String readStreamSafely(InputStream inputStream) {
        try (InputStream in = inputStream; ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[4096];
            int bytesRead;
            while ((bytesRead = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, bytesRead);
            }
            return buffer.toString(StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "";
        }
    }
}
