package com.telemetry.networkmonitor.service;

import java.util.List;

/**
 * Abstraction for executing local OS commands with bounded timeouts for telemetry collection.
 */
@FunctionalInterface
public interface SystemCommandExecutor {

    long DEFAULT_TIMEOUT_MS = 5000L;

    CommandResult execute(List<String> command);

    default CommandResult execute(List<String> command, long timeoutMs) {
        return execute(command);
    }

    /**
     * Immutable output of an executed system command.
     */
    record CommandResult(boolean success, int exitCode, String output) {
        public CommandResult {
            output = output == null ? "" : output;
        }
    }
}
