package com.telemetry.networkmonitor.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable telemetry history data point returned by {@code GET /api/history} and
 * {@code GET /api/devices/{id}/history}.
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

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Double batteryLevel;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Boolean charging;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Double backendLatencyMs;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final String networkConnectivity;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Boolean pageVisible;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Boolean browserOnline;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Long sessionUptimeSeconds;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Long successfulRequests;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Long failedRequests;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Double downlinkMbps;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Double rttMs;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Integer viewportWidth;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Integer viewportHeight;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final String connectionType;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final String effectiveConnectionType;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Boolean secureContext;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Double downlinkMaxMbps;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Boolean saveData;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Double deviceMemoryGb;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Integer hardwareConcurrency;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Double probeDownloadMbps;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Double probeUploadMbps;

    public TelemetryHistoryEntry(
            Instant timestamp,
            Double cpuUsage,
            Double memoryUsage,
            Double uploadBandwidthMbps,
            Double downloadBandwidthMbps,
            DeviceStatus deviceStatus,
            Double packetLoss) {
        this(timestamp, cpuUsage, memoryUsage, uploadBandwidthMbps, downloadBandwidthMbps,
                deviceStatus, packetLoss, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null);
    }

    public TelemetryHistoryEntry(
            Instant timestamp,
            Double cpuUsage,
            Double memoryUsage,
            Double uploadBandwidthMbps,
            Double downloadBandwidthMbps,
            DeviceStatus deviceStatus,
            Double packetLoss,
            Double batteryLevel,
            Boolean charging,
            Double backendLatencyMs,
            String networkConnectivity) {
        this(timestamp, cpuUsage, memoryUsage, uploadBandwidthMbps, downloadBandwidthMbps,
                deviceStatus, packetLoss, batteryLevel, charging, backendLatencyMs, networkConnectivity,
                null, null, null, null, null, null, null, null, null, null, null);
    }

    public TelemetryHistoryEntry(
            Instant timestamp,
            Double cpuUsage,
            Double memoryUsage,
            Double uploadBandwidthMbps,
            Double downloadBandwidthMbps,
            DeviceStatus deviceStatus,
            Double packetLoss,
            Double batteryLevel,
            Boolean charging,
            Double backendLatencyMs,
            String networkConnectivity,
            Boolean pageVisible,
            Boolean browserOnline,
            Long sessionUptimeSeconds,
            Long successfulRequests,
            Long failedRequests,
            Double downlinkMbps,
            Double rttMs,
            Integer viewportWidth,
            Integer viewportHeight,
            String connectionType,
            String effectiveConnectionType) {
        this(timestamp, cpuUsage, memoryUsage, uploadBandwidthMbps, downloadBandwidthMbps,
                deviceStatus, packetLoss, batteryLevel, charging, backendLatencyMs, networkConnectivity,
                pageVisible, browserOnline, sessionUptimeSeconds, successfulRequests, failedRequests,
                downlinkMbps, rttMs, viewportWidth, viewportHeight, connectionType, effectiveConnectionType,
                null, null, null, null, null, null, null);
    }

    public TelemetryHistoryEntry(
            Instant timestamp,
            Double cpuUsage,
            Double memoryUsage,
            Double uploadBandwidthMbps,
            Double downloadBandwidthMbps,
            DeviceStatus deviceStatus,
            Double packetLoss,
            Double batteryLevel,
            Boolean charging,
            Double backendLatencyMs,
            String networkConnectivity,
            Boolean pageVisible,
            Boolean browserOnline,
            Long sessionUptimeSeconds,
            Long successfulRequests,
            Long failedRequests,
            Double downlinkMbps,
            Double rttMs,
            Integer viewportWidth,
            Integer viewportHeight,
            String connectionType,
            String effectiveConnectionType,
            Boolean secureContext,
            Double downlinkMaxMbps,
            Boolean saveData,
            Double deviceMemoryGb,
            Integer hardwareConcurrency,
            Double probeDownloadMbps,
            Double probeUploadMbps) {
        this.timestamp = Objects.requireNonNull(timestamp, "Timestamp must not be null");
        this.cpuUsage = cpuUsage;
        this.memoryUsage = memoryUsage;
        this.uploadBandwidthMbps = uploadBandwidthMbps;
        this.downloadBandwidthMbps = downloadBandwidthMbps;
        this.deviceStatus = Objects.requireNonNull(deviceStatus, "Device status must not be null");
        this.packetLoss = packetLoss;
        this.batteryLevel = batteryLevel;
        this.charging = charging;
        this.backendLatencyMs = backendLatencyMs;
        this.networkConnectivity = networkConnectivity;
        this.pageVisible = pageVisible;
        this.browserOnline = browserOnline;
        this.sessionUptimeSeconds = sessionUptimeSeconds;
        this.successfulRequests = successfulRequests;
        this.failedRequests = failedRequests;
        this.downlinkMbps = downlinkMbps;
        this.rttMs = rttMs;
        this.viewportWidth = viewportWidth;
        this.viewportHeight = viewportHeight;
        this.connectionType = connectionType;
        this.effectiveConnectionType = effectiveConnectionType;
        this.secureContext = secureContext;
        this.downlinkMaxMbps = downlinkMaxMbps;
        this.saveData = saveData;
        this.deviceMemoryGb = deviceMemoryGb;
        this.hardwareConcurrency = hardwareConcurrency;
        this.probeDownloadMbps = probeDownloadMbps;
        this.probeUploadMbps = probeUploadMbps;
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
                record.getPacketLoss(),
                record.getBatteryLevel(),
                record.getCharging(),
                record.getBackendLatencyMs(),
                record.getNetworkConnectivity(),
                record.getPageVisible(),
                record.getBrowserOnline(),
                record.getSessionUptimeSeconds(),
                record.getSuccessfulRequests(),
                record.getFailedRequests(),
                record.getDownlinkMbps(),
                record.getRttMs(),
                record.getViewportWidth(),
                record.getViewportHeight(),
                record.getConnectionType(),
                record.getEffectiveConnectionType(),
                record.getSecureContext(),
                record.getDownlinkMaxMbps(),
                record.getSaveData(),
                record.getDeviceMemoryGb(),
                record.getHardwareConcurrency(),
                record.getProbeDownloadMbps(),
                record.getProbeUploadMbps());
    }

    public Instant getTimestamp() { return timestamp; }
    public Double getCpuUsage() { return cpuUsage; }
    public Double getMemoryUsage() { return memoryUsage; }
    public Double getUploadBandwidthMbps() { return uploadBandwidthMbps; }
    public Double getDownloadBandwidthMbps() { return downloadBandwidthMbps; }
    public DeviceStatus getDeviceStatus() { return deviceStatus; }
    public Double getPacketLoss() { return packetLoss; }
    public Double getBatteryLevel() { return batteryLevel; }
    public Boolean getCharging() { return charging; }
    public Double getBackendLatencyMs() { return backendLatencyMs; }
    public String getNetworkConnectivity() { return networkConnectivity; }
    public Boolean getPageVisible() { return pageVisible; }
    public Boolean getBrowserOnline() { return browserOnline; }
    public Long getSessionUptimeSeconds() { return sessionUptimeSeconds; }
    public Long getSuccessfulRequests() { return successfulRequests; }
    public Long getFailedRequests() { return failedRequests; }
    public Double getDownlinkMbps() { return downlinkMbps; }
    public Double getRttMs() { return rttMs; }
    public Integer getViewportWidth() { return viewportWidth; }
    public Integer getViewportHeight() { return viewportHeight; }
    public String getConnectionType() { return connectionType; }
    public String getEffectiveConnectionType() { return effectiveConnectionType; }
    public Boolean getSecureContext() { return secureContext; }
    public Double getDownlinkMaxMbps() { return downlinkMaxMbps; }
    public Boolean getSaveData() { return saveData; }
    public Double getDeviceMemoryGb() { return deviceMemoryGb; }
    public Integer getHardwareConcurrency() { return hardwareConcurrency; }
    public Double getProbeDownloadMbps() { return probeDownloadMbps; }
    public Double getProbeUploadMbps() { return probeUploadMbps; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TelemetryHistoryEntry that)) return false;
        return Objects.equals(timestamp, that.timestamp)
                && Objects.equals(cpuUsage, that.cpuUsage)
                && Objects.equals(memoryUsage, that.memoryUsage)
                && Objects.equals(uploadBandwidthMbps, that.uploadBandwidthMbps)
                && Objects.equals(downloadBandwidthMbps, that.downloadBandwidthMbps)
                && deviceStatus == that.deviceStatus
                && Objects.equals(packetLoss, that.packetLoss)
                && Objects.equals(batteryLevel, that.batteryLevel)
                && Objects.equals(charging, that.charging)
                && Objects.equals(backendLatencyMs, that.backendLatencyMs)
                && Objects.equals(networkConnectivity, that.networkConnectivity)
                && Objects.equals(pageVisible, that.pageVisible)
                && Objects.equals(browserOnline, that.browserOnline)
                && Objects.equals(sessionUptimeSeconds, that.sessionUptimeSeconds)
                && Objects.equals(successfulRequests, that.successfulRequests)
                && Objects.equals(failedRequests, that.failedRequests)
                && Objects.equals(downlinkMbps, that.downlinkMbps)
                && Objects.equals(rttMs, that.rttMs)
                && Objects.equals(viewportWidth, that.viewportWidth)
                && Objects.equals(viewportHeight, that.viewportHeight)
                && Objects.equals(connectionType, that.connectionType)
                && Objects.equals(effectiveConnectionType, that.effectiveConnectionType);
    }

    @Override
    public int hashCode() {
        return Objects.hash(timestamp, cpuUsage, memoryUsage, uploadBandwidthMbps, downloadBandwidthMbps,
                deviceStatus, packetLoss, batteryLevel, charging, backendLatencyMs, networkConnectivity,
                pageVisible, browserOnline, sessionUptimeSeconds, successfulRequests, failedRequests,
                downlinkMbps, rttMs, viewportWidth, viewportHeight, connectionType, effectiveConnectionType);
    }
}
