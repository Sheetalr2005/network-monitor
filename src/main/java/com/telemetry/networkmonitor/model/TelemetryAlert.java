package com.telemetry.networkmonitor.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable anomaly alert generated when a monitored telemetry metric exceeds a configured threshold.
 * Percentage metrics ({@code CPU_USAGE}, {@code MEMORY_USAGE}, {@code PACKET_LOSS}) are in {@code %};
 * {@code NETWORK_BANDWIDTH} is in {@code Mbps}.
 */
public final class TelemetryAlert {

    private final String deviceId;
    private final String deviceName;
    private final MetricType metric;
    private final double actualValue;
    private final double threshold;
    private final Instant timestamp;
    private final AlertSeverity severity;

    public TelemetryAlert(
            String deviceId,
            String deviceName,
            MetricType metric,
            double actualValue,
            double threshold,
            Instant timestamp,
            AlertSeverity severity) {
        this.deviceId = requireNonBlank(deviceId, "Device ID");
        this.deviceName = requireNonBlank(deviceName, "Device name");
        this.metric = Objects.requireNonNull(metric, "Metric must not be null");
        this.actualValue = requireFinite(actualValue, "Actual value");
        this.threshold = requireNonNegativeFinite(threshold, "Threshold");
        this.timestamp = Objects.requireNonNull(timestamp, "Timestamp must not be null");
        this.severity = Objects.requireNonNull(severity, "Severity must not be null");
    }

    private static String requireNonBlank(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value;
    }

    private static double requireFinite(double value, String fieldName) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(fieldName + " must be a finite number");
        }
        return value;
    }

    private static double requireNonNegativeFinite(double value, String fieldName) {
        requireFinite(value, fieldName);
        if (value < 0.0) {
            throw new IllegalArgumentException(fieldName + " must be non-negative");
        }
        return value;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public MetricType getMetric() {
        return metric;
    }

    public double getActualValue() {
        return actualValue;
    }

    public double getThreshold() {
        return threshold;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public AlertSeverity getSeverity() {
        return severity;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TelemetryAlert that)) {
            return false;
        }
        return Double.compare(actualValue, that.actualValue) == 0
                && Double.compare(threshold, that.threshold) == 0
                && Objects.equals(deviceId, that.deviceId)
                && Objects.equals(deviceName, that.deviceName)
                && metric == that.metric
                && Objects.equals(timestamp, that.timestamp)
                && severity == that.severity;
    }

    @Override
    public int hashCode() {
        return Objects.hash(deviceId, deviceName, metric, actualValue, threshold, timestamp, severity);
    }

    @Override
    public String toString() {
        return "TelemetryAlert{"
                + "deviceId='" + deviceId + '\''
                + ", deviceName='" + deviceName + '\''
                + ", metric=" + metric
                + ", actualValue=" + actualValue
                + ", threshold=" + threshold
                + ", timestamp=" + timestamp
                + ", severity=" + severity
                + '}';
    }
}
