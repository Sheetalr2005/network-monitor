package com.telemetry.networkmonitor.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.telemetry.networkmonitor.validation.FiniteNumber;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;
import java.util.Objects;

/**
 * Represents a single network telemetry snapshot for a monitored device.
 */
public class TelemetryRecord {

    private static final String IPV4_PATTERN =
            "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$";

    @NotBlank(message = "Device ID must not be blank")
    private String deviceId;

    @NotBlank(message = "Device name must not be blank")
    private String deviceName;

    @NotBlank(message = "IP address must not be blank")
    @Pattern(regexp = IPV4_PATTERN, message = "IP address must be a valid IPv4 address")
    private String ipAddress;

    @NotNull(message = "Timestamp must not be null")
    private Instant timestamp;

    @NotNull(message = "CPU usage must not be null")
    @DecimalMin(value = "0.0", message = "CPU usage must be at least 0.0%")
    @DecimalMax(value = "100.0", message = "CPU usage must not exceed 100.0%")
    private Double cpuUsage;

    @NotNull(message = "Memory usage must not be null")
    @DecimalMin(value = "0.0", message = "Memory usage must be at least 0.0%")
    @DecimalMax(value = "100.0", message = "Memory usage must not exceed 100.0%")
    private Double memoryUsage;

    /**
     * Network bandwidth usage in Mbps.
     */
    @NotNull(message = "Network bandwidth must not be null")
    @FiniteNumber(message = "Network bandwidth must be a finite number")
    @DecimalMin(value = "0.0", message = "Network bandwidth must be non-negative")
    private Double networkBandwidth;

    /**
     * Optional upload throughput in Mbps when directional counters are available.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Upload bandwidth must be a finite number")
    @DecimalMin(value = "0.0", message = "Upload bandwidth must be non-negative")
    private Double uploadBandwidthMbps;

    /**
     * Optional download throughput in Mbps when directional counters are available.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Download bandwidth must be a finite number")
    @DecimalMin(value = "0.0", message = "Download bandwidth must be non-negative")
    private Double downloadBandwidthMbps;

    @NotNull(message = "Packet loss must not be null")
    @DecimalMin(value = "0.0", message = "Packet loss must be at least 0.0%")
    @DecimalMax(value = "100.0", message = "Packet loss must not exceed 100.0%")
    private Double packetLoss;

    @NotNull(message = "Device status must not be null")
    private DeviceStatus deviceStatus;

    public TelemetryRecord() {
    }

    public TelemetryRecord(
            String deviceId,
            String deviceName,
            String ipAddress,
            Instant timestamp,
            Double cpuUsage,
            Double memoryUsage,
            Double networkBandwidth,
            Double packetLoss,
            DeviceStatus deviceStatus) {
        this.deviceId = deviceId;
        this.deviceName = deviceName;
        this.ipAddress = ipAddress;
        this.timestamp = timestamp;
        this.cpuUsage = cpuUsage;
        this.memoryUsage = memoryUsage;
        this.networkBandwidth = networkBandwidth;
        this.packetLoss = packetLoss;
        this.deviceStatus = deviceStatus;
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

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TelemetryRecord that)) {
            return false;
        }
        return Objects.equals(deviceId, that.deviceId)
                && Objects.equals(deviceName, that.deviceName)
                && Objects.equals(ipAddress, that.ipAddress)
                && Objects.equals(timestamp, that.timestamp)
                && Objects.equals(cpuUsage, that.cpuUsage)
                && Objects.equals(memoryUsage, that.memoryUsage)
                && Objects.equals(networkBandwidth, that.networkBandwidth)
                && Objects.equals(uploadBandwidthMbps, that.uploadBandwidthMbps)
                && Objects.equals(downloadBandwidthMbps, that.downloadBandwidthMbps)
                && Objects.equals(packetLoss, that.packetLoss)
                && deviceStatus == that.deviceStatus;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                deviceId,
                deviceName,
                ipAddress,
                timestamp,
                cpuUsage,
                memoryUsage,
                networkBandwidth,
                uploadBandwidthMbps,
                downloadBandwidthMbps,
                packetLoss,
                deviceStatus);
    }

    @Override
    public String toString() {
        return "TelemetryRecord{"
                + "deviceId='" + deviceId + '\''
                + ", deviceName='" + deviceName + '\''
                + ", ipAddress='" + ipAddress + '\''
                + ", timestamp=" + timestamp
                + ", cpuUsage=" + cpuUsage
                + ", memoryUsage=" + memoryUsage
                + ", networkBandwidth=" + networkBandwidth
                + ", uploadBandwidthMbps=" + uploadBandwidthMbps
                + ", downloadBandwidthMbps=" + downloadBandwidthMbps
                + ", packetLoss=" + packetLoss
                + ", deviceStatus=" + deviceStatus
                + '}';
    }
}
