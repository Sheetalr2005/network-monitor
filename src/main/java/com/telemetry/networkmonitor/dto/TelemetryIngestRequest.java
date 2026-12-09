package com.telemetry.networkmonitor.dto;

import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.validation.FiniteNumber;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * Validated request payload accepted by {@code POST /api/telemetry} in {@code ingest} mode.
 * Keeps ingestion-specific size and identifier bounds separate from {@link TelemetryRecord}
 * so existing sample-mode behavior remains unchanged.
 */
public class TelemetryIngestRequest {

    public static final String DEVICE_ID_REGEX = "^[A-Za-z0-9_-]{1,64}$";
    private static final String IPV4_PATTERN =
            "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$";

    @NotBlank(message = "Device ID must not be blank")
    @Size(max = 64, message = "Device ID must not exceed 64 characters")
    @Pattern(
            regexp = DEVICE_ID_REGEX,
            message = "Device ID must be 1-64 characters and contain only letters, numbers, hyphens, or underscores")
    private String deviceId;

    @NotBlank(message = "Device name must not be blank")
    @Size(max = 128, message = "Device name must not exceed 128 characters")
    private String deviceName;

    @NotBlank(message = "IP address must not be blank")
    @Pattern(regexp = IPV4_PATTERN, message = "IP address must be a valid IPv4 address")
    private String ipAddress;

    @NotNull(message = "Timestamp must not be null")
    private Instant timestamp;

    @FiniteNumber(message = "CPU usage must be a finite number")
    @DecimalMin(value = "0.0", message = "CPU usage must be at least 0.0%")
    @DecimalMax(value = "100.0", message = "CPU usage must not exceed 100.0%")
    private Double cpuUsage;

    @FiniteNumber(message = "Memory usage must be a finite number")
    @DecimalMin(value = "0.0", message = "Memory usage must be at least 0.0%")
    @DecimalMax(value = "100.0", message = "Memory usage must not exceed 100.0%")
    private Double memoryUsage;

    @FiniteNumber(message = "Network bandwidth must be a finite number")
    @DecimalMin(value = "0.0", message = "Network bandwidth must be non-negative")
    private Double networkBandwidth;

    @FiniteNumber(message = "Upload bandwidth must be a finite number")
    @DecimalMin(value = "0.0", message = "Upload bandwidth must be non-negative")
    private Double uploadBandwidthMbps;

    @FiniteNumber(message = "Download bandwidth must be a finite number")
    @DecimalMin(value = "0.0", message = "Download bandwidth must be non-negative")
    private Double downloadBandwidthMbps;

    @FiniteNumber(message = "Packet loss must be a finite number")
    @DecimalMin(value = "0.0", message = "Packet loss must be at least 0.0%")
    @DecimalMax(value = "100.0", message = "Packet loss must not exceed 100.0%")
    private Double packetLoss;

    @NotNull(message = "Device status must not be null")
    private DeviceStatus deviceStatus;

    public TelemetryRecord toTelemetryRecord() {
        TelemetryRecord record = new TelemetryRecord(
                deviceId,
                deviceName,
                ipAddress,
                timestamp,
                cpuUsage,
                memoryUsage,
                networkBandwidth,
                packetLoss,
                deviceStatus);
        record.setUploadBandwidthMbps(uploadBandwidthMbps);
        record.setDownloadBandwidthMbps(downloadBandwidthMbps);
        return record;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String deviceName) {
        this.deviceName = deviceName;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(Instant timestamp) {
        this.timestamp = timestamp;
    }

    public Double getCpuUsage() {
        return cpuUsage;
    }

    public void setCpuUsage(Double cpuUsage) {
        this.cpuUsage = cpuUsage;
    }

    public Double getMemoryUsage() {
        return memoryUsage;
    }

    public void setMemoryUsage(Double memoryUsage) {
        this.memoryUsage = memoryUsage;
    }

    public Double getNetworkBandwidth() {
        return networkBandwidth;
    }

    public void setNetworkBandwidth(Double networkBandwidth) {
        this.networkBandwidth = networkBandwidth;
    }

    public Double getUploadBandwidthMbps() {
        return uploadBandwidthMbps;
    }

    public void setUploadBandwidthMbps(Double uploadBandwidthMbps) {
        this.uploadBandwidthMbps = uploadBandwidthMbps;
    }

    public Double getDownloadBandwidthMbps() {
        return downloadBandwidthMbps;
    }

    public void setDownloadBandwidthMbps(Double downloadBandwidthMbps) {
        this.downloadBandwidthMbps = downloadBandwidthMbps;
    }

    public Double getPacketLoss() {
        return packetLoss;
    }

    public void setPacketLoss(Double packetLoss) {
        this.packetLoss = packetLoss;
    }

    public DeviceStatus getDeviceStatus() {
        return deviceStatus;
    }

    public void setDeviceStatus(DeviceStatus deviceStatus) {
        this.deviceStatus = deviceStatus;
    }
}
