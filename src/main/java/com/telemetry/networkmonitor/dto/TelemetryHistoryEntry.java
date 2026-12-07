package com.telemetry.networkmonitor.dto;

import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable telemetry history data point returned by {@code GET /api/history}.
 * Unavailable metrics remain {@code null} rather than being fabricated.
 */
public final class TelemetryHistoryEntry {

    private final Instant timestamp;
    private final Double cpuUsage;
    private final Double memoryUsage;
    private final Double uploadBandwidthMbps;
    private final Double downloadBandwidthMbps;
    private final DeviceStatus deviceStatus;
    private final Double packetLoss;

    public TelemetryHistoryEntry(
            Instant timestamp,
            Double cpuUsage,
            Double memoryUsage,
            Double uploadBandwidthMbps,
            Double downloadBandwidthMbps,
            DeviceStatus deviceStatus,
            Double packetLoss) {
        this.timestamp = Objects.requireNonNull(timestamp, "Timestamp must not be null");
        this.cpuUsage = cpuUsage;
        this.memoryUsage = memoryUsage;
        this.uploadBandwidthMbps = uploadBandwidthMbps;
        this.downloadBandwidthMbps = downloadBandwidthMbps;
        this.deviceStatus = Objects.requireNonNull(deviceStatus, "Device status must not be null");
        this.packetLoss = packetLoss;
    }

    public static TelemetryHistoryEntry fromRecord(TelemetryRecord record) {
        Objects.requireNonNull(record, "TelemetryRecord must not be null");
        return new TelemetryHistoryEntry(
                record.getTimestamp(),
                record.getCpuUsage(),
                record.getMemoryUsage(),
                record.getUploadBandwidthMbps(),
                record.getDownloadBandwidthMbps(),
                record.getDeviceStatus(),
                record.getPacketLoss());
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public Double getCpuUsage() {
        return cpuUsage;
    }

    public Double getMemoryUsage() {
        return memoryUsage;
    }

    public Double getUploadBandwidthMbps() {
        return uploadBandwidthMbps;
    }

    public Double getDownloadBandwidthMbps() {
        return downloadBandwidthMbps;
    }

    public DeviceStatus getDeviceStatus() {
        return deviceStatus;
    }

    public Double getPacketLoss() {
        return packetLoss;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TelemetryHistoryEntry that)) {
            return false;
        }
        return Objects.equals(timestamp, that.timestamp)
                && Objects.equals(cpuUsage, that.cpuUsage)
                && Objects.equals(memoryUsage, that.memoryUsage)
                && Objects.equals(uploadBandwidthMbps, that.uploadBandwidthMbps)
                && Objects.equals(downloadBandwidthMbps, that.downloadBandwidthMbps)
                && deviceStatus == that.deviceStatus
                && Objects.equals(packetLoss, that.packetLoss);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                timestamp,
                cpuUsage,
                memoryUsage,
                uploadBandwidthMbps,
                downloadBandwidthMbps,
                deviceStatus,
                packetLoss);
    }

    @Override
    public String toString() {
        return "TelemetryHistoryEntry{"
                + "timestamp=" + timestamp
                + ", cpuUsage=" + cpuUsage
                + ", memoryUsage=" + memoryUsage
                + ", uploadBandwidthMbps=" + uploadBandwidthMbps
                + ", downloadBandwidthMbps=" + downloadBandwidthMbps
                + ", deviceStatus=" + deviceStatus
                + ", packetLoss=" + packetLoss
                + '}';
    }
}
