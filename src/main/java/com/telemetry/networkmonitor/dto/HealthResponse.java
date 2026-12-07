package com.telemetry.networkmonitor.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.Objects;

/**
 * Response payload for the {@code GET /api/health} endpoint.
 */
public final class HealthResponse {

    private final String status;
    private final String applicationName;
    private final int loadedDevices;
    private final int activeAlerts;
    private final Instant timestamp;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final String sourceMode;

    public HealthResponse(
            String status,
            String applicationName,
            int loadedDevices,
            int activeAlerts,
            Instant timestamp) {
        this(status, applicationName, loadedDevices, activeAlerts, timestamp, null);
    }

    public HealthResponse(
            String status,
            String applicationName,
            int loadedDevices,
            int activeAlerts,
            Instant timestamp,
            String sourceMode) {
        this.status = Objects.requireNonNull(status, "Status must not be null");
        this.applicationName = Objects.requireNonNull(applicationName, "Application name must not be null");
        this.loadedDevices = loadedDevices;
        this.activeAlerts = activeAlerts;
        this.timestamp = Objects.requireNonNull(timestamp, "Timestamp must not be null");
        this.sourceMode = sourceMode;
    }

    public String getStatus() {
        return status;
    }

    public String getApplicationName() {
        return applicationName;
    }

    public int getLoadedDevices() {
        return loadedDevices;
    }

    public int getActiveAlerts() {
        return activeAlerts;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public String getSourceMode() {
        return sourceMode;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof HealthResponse that)) {
            return false;
        }
        return loadedDevices == that.loadedDevices
                && activeAlerts == that.activeAlerts
                && Objects.equals(status, that.status)
                && Objects.equals(applicationName, that.applicationName)
                && Objects.equals(timestamp, that.timestamp)
                && Objects.equals(sourceMode, that.sourceMode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(status, applicationName, loadedDevices, activeAlerts, timestamp, sourceMode);
    }

    @Override
    public String toString() {
        return "HealthResponse{"
                + "status='" + status + '\''
                + ", applicationName='" + applicationName + '\''
                + ", loadedDevices=" + loadedDevices
                + ", activeAlerts=" + activeAlerts
                + ", timestamp=" + timestamp
                + ", sourceMode='" + sourceMode + '\''
                + '}';
    }
}
