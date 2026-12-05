package com.telemetry.networkmonitor.dto;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Standardized error payload returned by the REST API for 4xx and 5xx responses.
 */
public final class ApiErrorResponse {

    private final Instant timestamp;
    private final int status;
    private final String error;
    private final String message;
    private final String path;
    private final List<String> details;

    public ApiErrorResponse(
            Instant timestamp,
            int status,
            String error,
            String message,
            String path,
            List<String> details) {
        this.timestamp = Objects.requireNonNull(timestamp, "Timestamp must not be null");
        this.status = status;
        this.error = Objects.requireNonNull(error, "Error must not be null");
        this.message = Objects.requireNonNull(message, "Message must not be null");
        this.path = Objects.requireNonNull(path, "Path must not be null");
        this.details = details == null ? List.of() : List.copyOf(details);
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public int getStatus() {
        return status;
    }

    public String getError() {
        return error;
    }

    public String getMessage() {
        return message;
    }

    public String getPath() {
        return path;
    }

    public List<String> getDetails() {
        return details;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ApiErrorResponse that)) {
            return false;
        }
        return status == that.status
                && Objects.equals(timestamp, that.timestamp)
                && Objects.equals(error, that.error)
                && Objects.equals(message, that.message)
                && Objects.equals(path, that.path)
                && Objects.equals(details, that.details);
    }

    @Override
    public int hashCode() {
        return Objects.hash(timestamp, status, error, message, path, details);
    }

    @Override
    public String toString() {
        return "ApiErrorResponse{"
                + "timestamp=" + timestamp
                + ", status=" + status
                + ", error='" + error + '\''
                + ", message='" + message + '\''
                + ", path='" + path + '\''
                + ", details=" + details
                + '}';
    }
}
