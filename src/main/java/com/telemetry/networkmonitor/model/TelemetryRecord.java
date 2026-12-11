package com.telemetry.networkmonitor.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.telemetry.networkmonitor.validation.FiniteNumber;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;
import java.util.List;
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

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Upload bandwidth must be a finite number")
    @DecimalMin(value = "0.0", message = "Upload bandwidth must be non-negative")
    private Double uploadBandwidthMbps;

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

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private DevicePlatform platform;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String deviceType;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String osVersion;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String networkInterface;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Battery level must be a finite number")
    @DecimalMin(value = "0.0", message = "Battery level must be at least 0.0%")
    @DecimalMax(value = "100.0", message = "Battery level must not exceed 100.0%")
    private Double batteryLevel;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean charging;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String networkConnectivity;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Backend latency must be a finite number")
    @DecimalMin(value = "0.0", message = "Backend latency must be non-negative")
    private Double backendLatencyMs;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant lastSeen;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean connected;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean stale;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String connectionState;

    // Optional Safari / mobile browser diagnostic fields
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String browserName;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String browserVersion;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String userAgent;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String language;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private List<String> languages;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String timezone;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Screen width must be non-negative")
    private Integer screenWidth;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Screen height must be non-negative")
    private Integer screenHeight;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Available screen width must be non-negative")
    private Integer availableScreenWidth;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Available screen height must be non-negative")
    private Integer availableScreenHeight;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Viewport width must be non-negative")
    private Integer viewportWidth;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Viewport height must be non-negative")
    private Integer viewportHeight;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Device pixel ratio must be a finite number")
    @DecimalMin(value = "0.0", message = "Device pixel ratio must be non-negative")
    private Double devicePixelRatio;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String screenOrientation;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Touch-point count must be non-negative")
    private Integer maxTouchPoints;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean pageVisible;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean browserOnline;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Session uptime must be non-negative")
    private Long sessionUptimeSeconds;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Successful request count must be non-negative")
    private Long successfulRequests;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Failed request count must be non-negative")
    private Long failedRequests;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant lastSuccessfulHeartbeat;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String connectionType;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String effectiveConnectionType;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Downlink hint must be a finite number")
    @DecimalMin(value = "0.0", message = "Downlink hint must be non-negative")
    private Double downlinkMbps;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "RTT hint must be a finite number")
    @DecimalMin(value = "0.0", message = "RTT hint must be non-negative")
    private Double rttMs;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String batteryReason;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean connectionApiSupported;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean batteryApiSupported;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean wakeLockSupported;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean wakeLockActive;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean secureContext;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Battery charging time must be a finite number")
    @DecimalMin(value = "0.0", message = "Battery charging time must be non-negative")
    private Double batteryChargingTimeSeconds;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Battery discharging time must be a finite number")
    @DecimalMin(value = "0.0", message = "Battery discharging time must be non-negative")
    private Double batteryDischargingTimeSeconds;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Max downlink hint must be a finite number")
    @DecimalMin(value = "0.0", message = "Max downlink hint must be non-negative")
    private Double downlinkMaxMbps;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean saveData;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Device memory hint must be a finite number")
    @DecimalMin(value = "0.0", message = "Device memory hint must be non-negative")
    private Double deviceMemoryGb;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Min(value = 0, message = "Hardware concurrency must be non-negative")
    private Integer hardwareConcurrency;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Probe download throughput must be a finite number")
    @DecimalMin(value = "0.0", message = "Probe download throughput must be non-negative")
    private Double probeDownloadMbps;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @FiniteNumber(message = "Probe upload throughput must be a finite number")
    @DecimalMin(value = "0.0", message = "Probe upload throughput must be non-negative")
    private Double probeUploadMbps;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String probeMeasuredAt;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String connectionReason;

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

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public String getDeviceName() { return deviceName; }
    public void setDeviceName(String deviceName) { this.deviceName = deviceName; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }
    public Double getCpuUsage() { return cpuUsage; }
    public void setCpuUsage(Double cpuUsage) { this.cpuUsage = cpuUsage; }
    public Double getMemoryUsage() { return memoryUsage; }
    public void setMemoryUsage(Double memoryUsage) { this.memoryUsage = memoryUsage; }
    public Double getNetworkBandwidth() { return networkBandwidth; }
    public void setNetworkBandwidth(Double networkBandwidth) { this.networkBandwidth = networkBandwidth; }
    public Double getUploadBandwidthMbps() { return uploadBandwidthMbps; }
    public void setUploadBandwidthMbps(Double uploadBandwidthMbps) { this.uploadBandwidthMbps = uploadBandwidthMbps; }
    public Double getDownloadBandwidthMbps() { return downloadBandwidthMbps; }
    public void setDownloadBandwidthMbps(Double downloadBandwidthMbps) { this.downloadBandwidthMbps = downloadBandwidthMbps; }
    public Double getPacketLoss() { return packetLoss; }
    public void setPacketLoss(Double packetLoss) { this.packetLoss = packetLoss; }
    public DeviceStatus getDeviceStatus() { return deviceStatus; }
    public void setDeviceStatus(DeviceStatus deviceStatus) { this.deviceStatus = deviceStatus; }
    public DevicePlatform getPlatform() { return platform; }
    public void setPlatform(DevicePlatform platform) { this.platform = platform; }
    public String getDeviceType() { return deviceType; }
    public void setDeviceType(String deviceType) { this.deviceType = deviceType; }
    public String getOsVersion() { return osVersion; }
    public void setOsVersion(String osVersion) { this.osVersion = osVersion; }
    public String getNetworkInterface() { return networkInterface; }
    public void setNetworkInterface(String networkInterface) { this.networkInterface = networkInterface; }
    public Double getBatteryLevel() { return batteryLevel; }
    public void setBatteryLevel(Double batteryLevel) { this.batteryLevel = batteryLevel; }
    public Boolean getCharging() { return charging; }
    public void setCharging(Boolean charging) { this.charging = charging; }
    public String getNetworkConnectivity() { return networkConnectivity; }
    public void setNetworkConnectivity(String networkConnectivity) { this.networkConnectivity = networkConnectivity; }
    public Double getBackendLatencyMs() { return backendLatencyMs; }
    public void setBackendLatencyMs(Double backendLatencyMs) { this.backendLatencyMs = backendLatencyMs; }
    public Instant getLastSeen() { return lastSeen; }
    public void setLastSeen(Instant lastSeen) { this.lastSeen = lastSeen; }
    public Boolean getConnected() { return connected; }
    public void setConnected(Boolean connected) { this.connected = connected; }
    public Boolean getStale() { return stale; }
    public void setStale(Boolean stale) { this.stale = stale; }
    public String getConnectionState() { return connectionState; }
    public void setConnectionState(String connectionState) { this.connectionState = connectionState; }
    public String getBrowserName() { return browserName; }
    public void setBrowserName(String browserName) { this.browserName = browserName; }
    public String getBrowserVersion() { return browserVersion; }
    public void setBrowserVersion(String browserVersion) { this.browserVersion = browserVersion; }
    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public List<String> getLanguages() { return languages; }
    public void setLanguages(List<String> languages) { this.languages = languages == null ? null : List.copyOf(languages); }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public Integer getScreenWidth() { return screenWidth; }
    public void setScreenWidth(Integer screenWidth) { this.screenWidth = screenWidth; }
    public Integer getScreenHeight() { return screenHeight; }
    public void setScreenHeight(Integer screenHeight) { this.screenHeight = screenHeight; }
    public Integer getAvailableScreenWidth() { return availableScreenWidth; }
    public void setAvailableScreenWidth(Integer availableScreenWidth) { this.availableScreenWidth = availableScreenWidth; }
    public Integer getAvailableScreenHeight() { return availableScreenHeight; }
    public void setAvailableScreenHeight(Integer availableScreenHeight) { this.availableScreenHeight = availableScreenHeight; }
    public Integer getViewportWidth() { return viewportWidth; }
    public void setViewportWidth(Integer viewportWidth) { this.viewportWidth = viewportWidth; }
    public Integer getViewportHeight() { return viewportHeight; }
    public void setViewportHeight(Integer viewportHeight) { this.viewportHeight = viewportHeight; }
    public Double getDevicePixelRatio() { return devicePixelRatio; }
    public void setDevicePixelRatio(Double devicePixelRatio) { this.devicePixelRatio = devicePixelRatio; }
    public String getScreenOrientation() { return screenOrientation; }
    public void setScreenOrientation(String screenOrientation) { this.screenOrientation = screenOrientation; }
    public Integer getMaxTouchPoints() { return maxTouchPoints; }
    public void setMaxTouchPoints(Integer maxTouchPoints) { this.maxTouchPoints = maxTouchPoints; }
    public Boolean getPageVisible() { return pageVisible; }
    public void setPageVisible(Boolean pageVisible) { this.pageVisible = pageVisible; }
    public Boolean getBrowserOnline() { return browserOnline; }
    public void setBrowserOnline(Boolean browserOnline) { this.browserOnline = browserOnline; }
    public Long getSessionUptimeSeconds() { return sessionUptimeSeconds; }
    public void setSessionUptimeSeconds(Long sessionUptimeSeconds) { this.sessionUptimeSeconds = sessionUptimeSeconds; }
    public Long getSuccessfulRequests() { return successfulRequests; }
    public void setSuccessfulRequests(Long successfulRequests) { this.successfulRequests = successfulRequests; }
    public Long getFailedRequests() { return failedRequests; }
    public void setFailedRequests(Long failedRequests) { this.failedRequests = failedRequests; }
    public Instant getLastSuccessfulHeartbeat() { return lastSuccessfulHeartbeat; }
    public void setLastSuccessfulHeartbeat(Instant lastSuccessfulHeartbeat) { this.lastSuccessfulHeartbeat = lastSuccessfulHeartbeat; }
    public String getConnectionType() { return connectionType; }
    public void setConnectionType(String connectionType) { this.connectionType = connectionType; }
    public String getEffectiveConnectionType() { return effectiveConnectionType; }
    public void setEffectiveConnectionType(String effectiveConnectionType) { this.effectiveConnectionType = effectiveConnectionType; }
    public Double getDownlinkMbps() { return downlinkMbps; }
    public void setDownlinkMbps(Double downlinkMbps) { this.downlinkMbps = downlinkMbps; }
    public Double getRttMs() { return rttMs; }
    public void setRttMs(Double rttMs) { this.rttMs = rttMs; }
    public String getBatteryReason() { return batteryReason; }
    public void setBatteryReason(String batteryReason) { this.batteryReason = batteryReason; }
    public Boolean getConnectionApiSupported() { return connectionApiSupported; }
    public void setConnectionApiSupported(Boolean connectionApiSupported) { this.connectionApiSupported = connectionApiSupported; }
    public Boolean getBatteryApiSupported() { return batteryApiSupported; }
    public void setBatteryApiSupported(Boolean batteryApiSupported) { this.batteryApiSupported = batteryApiSupported; }
    public Boolean getWakeLockSupported() { return wakeLockSupported; }
    public void setWakeLockSupported(Boolean wakeLockSupported) { this.wakeLockSupported = wakeLockSupported; }
    public Boolean getWakeLockActive() { return wakeLockActive; }
    public void setWakeLockActive(Boolean wakeLockActive) { this.wakeLockActive = wakeLockActive; }
    public Boolean getSecureContext() { return secureContext; }
    public void setSecureContext(Boolean secureContext) { this.secureContext = secureContext; }
    public Double getBatteryChargingTimeSeconds() { return batteryChargingTimeSeconds; }
    public void setBatteryChargingTimeSeconds(Double batteryChargingTimeSeconds) { this.batteryChargingTimeSeconds = batteryChargingTimeSeconds; }
    public Double getBatteryDischargingTimeSeconds() { return batteryDischargingTimeSeconds; }
    public void setBatteryDischargingTimeSeconds(Double batteryDischargingTimeSeconds) { this.batteryDischargingTimeSeconds = batteryDischargingTimeSeconds; }
    public Double getDownlinkMaxMbps() { return downlinkMaxMbps; }
    public void setDownlinkMaxMbps(Double downlinkMaxMbps) { this.downlinkMaxMbps = downlinkMaxMbps; }
    public Boolean getSaveData() { return saveData; }
    public void setSaveData(Boolean saveData) { this.saveData = saveData; }
    public Double getDeviceMemoryGb() { return deviceMemoryGb; }
    public void setDeviceMemoryGb(Double deviceMemoryGb) { this.deviceMemoryGb = deviceMemoryGb; }
    public Integer getHardwareConcurrency() { return hardwareConcurrency; }
    public void setHardwareConcurrency(Integer hardwareConcurrency) { this.hardwareConcurrency = hardwareConcurrency; }
    public Double getProbeDownloadMbps() { return probeDownloadMbps; }
    public void setProbeDownloadMbps(Double probeDownloadMbps) { this.probeDownloadMbps = probeDownloadMbps; }
    public Double getProbeUploadMbps() { return probeUploadMbps; }
    public void setProbeUploadMbps(Double probeUploadMbps) { this.probeUploadMbps = probeUploadMbps; }
    public String getProbeMeasuredAt() { return probeMeasuredAt; }
    public void setProbeMeasuredAt(String probeMeasuredAt) { this.probeMeasuredAt = probeMeasuredAt; }
    public String getConnectionReason() { return connectionReason; }
    public void setConnectionReason(String connectionReason) { this.connectionReason = connectionReason; }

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
                && deviceStatus == that.deviceStatus
                && platform == that.platform
                && Objects.equals(deviceType, that.deviceType)
                && Objects.equals(osVersion, that.osVersion)
                && Objects.equals(networkInterface, that.networkInterface)
                && Objects.equals(batteryLevel, that.batteryLevel)
                && Objects.equals(charging, that.charging)
                && Objects.equals(networkConnectivity, that.networkConnectivity)
                && Objects.equals(backendLatencyMs, that.backendLatencyMs);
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
                deviceStatus,
                platform,
                deviceType,
                osVersion,
                networkInterface,
                batteryLevel,
                charging,
                networkConnectivity,
                backendLatencyMs);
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
                + ", platform=" + platform
                + ", deviceType='" + deviceType + '\''
                + ", osVersion='" + osVersion + '\''
                + ", networkInterface='" + networkInterface + '\''
                + ", batteryLevel=" + batteryLevel
                + ", charging=" + charging
                + ", networkConnectivity='" + networkConnectivity + '\''
                + ", backendLatencyMs=" + backendLatencyMs
                + ", lastSeen=" + lastSeen
                + ", connected=" + connected
                + ", stale=" + stale
                + ", connectionState='" + connectionState + '\''
                + '}';
    }
}
