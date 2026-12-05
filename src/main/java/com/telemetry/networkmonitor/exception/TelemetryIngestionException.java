package com.telemetry.networkmonitor.exception;

import java.util.List;

/**
 * Thrown when telemetry JSON data cannot be read, parsed, or fails validation.
 */
public class TelemetryIngestionException extends RuntimeException {

    private final List<String> validationErrors;

    public TelemetryIngestionException(String message) {
        super(message);
        this.validationErrors = List.of();
    }

    public TelemetryIngestionException(String message, Throwable cause) {
        super(message, cause);
        this.validationErrors = List.of();
    }

    public TelemetryIngestionException(String message, List<String> validationErrors) {
        super(message);
        this.validationErrors = validationErrors == null
                ? List.of()
                : List.copyOf(validationErrors);
    }

    public List<String> getValidationErrors() {
        return validationErrors;
    }
}
