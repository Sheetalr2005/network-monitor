package com.telemetry.networkmonitor.dto;

import com.telemetry.networkmonitor.model.DevicePlatform;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.validation.FiniteNumber;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * Common multi-platform telemetry ingestion DTO accepted by {@code POST /api/telemetry}.
 * Platform-unsupported metrics should be sent as {@code null} rather than fabricated zeros.
 */
public class TelemetryIngestionRequest {

    private static final String DEVICE_ID_REGEX = "^[A-Za-z0-9_-]{1,64}$";
    private static final String IPV4_PATTERN =
            "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$";

    @NotBlank(message = "Device ID must not be blank")
    @Pattern(
            regexp = DEVICE_ID_REGEX,
            message = "Device ID must be 1-64 characters and contain only letters, numbers, hyphens, or underscores")
    private String deviceId;

    @NotBlank(message = "Device name must not be blank")
    @Size(max = 128, message = "Device name must not exceed 128 characters")
    private String deviceName;

    @NotNull(message = "Platform must not be null")
    private DevicePlatform platform;

    @Size(max = 64, message = "Device type must not exceed 64 characters")
    private String deviceType;

    @Size(max = 128, message = "OS version must not exceed 128 characters")
    private String osVersion;

    @Pattern(regexp = IPV4_PATTERN, message = "IP address must be a valid IPv4 address")
    private String ipAddress;

    @Size(max = 64, message = "Network interface must not exceed 64 characters")
    private String networkInterface;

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

    @FiniteNumber(message = "Battery level must be a finite number")
    @DecimalMin(value = "0.0", message = "Battery level must be at least 0.0%")
    @DecimalMax(value = "100.0", message = "Battery level must not exceed 100.0%")
    private Double batteryLevel;

    private Boolean charging;

    @Size(max = 64, message = "Network connectivity must not exceed 64 characters")
    private String networkConnectivity;

    @FiniteNumber(message = "Backend latency must be a finite number")
    @DecimalMin(value = "0.0", message = "Backend latency must be non-negative")
    private Double backendLatencyMs;

    private DeviceStatus deviceStatus;

    // Optional browser diagnostic fields (Safari / mobile web client)
    @Size(max = 64, message = "Browser name must not exceed 64 characters")
    private String browserName;

    @Size(max = 64, message = "Browser version must not exceed 64 characters")
    private String browserVersion;

    @Size(max = 512, message = "User agent must not exceed 512 characters")
    private String userAgent;

    @Size(max = 32, message = "Language must not exceed 32 characters")
    private String language;

    @Size(max = 16, message = "Languages list must not exceed 16 entries")
    private List<@Size(max = 32) String> languages;

    @Size(max = 64, message = "Timezone must not exceed 64 characters")
    private String timezone;

    @Min(value = 0, message = "Screen width must be non-negative")
    private Integer screenWidth;

    @Min(value = 0, message = "Screen height must be non-negative")
    private Integer screenHeight;

    @Min(value = 0, message = "Available screen width must be non-negative")
    private Integer availableScreenWidth;

    @Min(value = 0, message = "Available screen height must be non-negative")
    private Integer availableScreenHeight;

    @Min(value = 0, message = "Viewport width must be non-negative")
    private Integer viewportWidth;

    @Min(value = 0, message = "Viewport height must be non-negative")
    private Integer viewportHeight;

    @FiniteNumber(message = "Device pixel ratio must be a finite number")
    @DecimalMin(value = "0.0", message = "Device pixel ratio must be non-negative")
    private Double devicePixelRatio;

    @Size(max = 64, message = "Screen orientation must not exceed 64 characters")
    private String screenOrientation;

    @Min(value = 0, message = "Touch-point count must be non-negative")
    private Integer maxTouchPoints;

    private Boolean pageVisible;
    private Boolean browserOnline;

    @Min(value = 0, message = "Session uptime must be non-negative")
    private Long sessionUptimeSeconds;

    @Min(value = 0, message = "Successful request count must be non-negative")
    private Long successfulRequests;

    @Min(value = 0, message = "Failed request count must be non-negative")
    private Long failedRequests;

    private Instant lastSuccessfulHeartbeat;

    @Size(max = 64, message = "Connection type must not exceed 64 characters")
    private String connectionType;

    @Size(max = 64, message = "Effective connection type must not exceed 64 characters")
    private String effectiveConnectionType;

    @FiniteNumber(message = "Downlink hint must be a finite number")
    @DecimalMin(value = "0.0", message = "Downlink hint must be non-negative")
    private Double downlinkMbps;

    @FiniteNumber(message = "RTT hint must be a finite number")
    @DecimalMin(value = "0.0", message = "RTT hint must be non-negative")
    private Double rttMs;

    @Size(max = 160, message = "Battery reason must not exceed 160 characters")
    private String batteryReason;

    private Boolean connectionApiSupported;
    private Boolean batteryApiSupported;
    private Boolean wakeLockSupported;
    private Boolean wakeLockActive;
    private Boolean secureContext;

    @FiniteNumber(message = "Battery charging time must be a finite number")
    @DecimalMin(value = "0.0", message = "Battery charging time must be non-negative")
    private Double batteryChargingTimeSeconds;

    @FiniteNumber(message = "Battery discharging time must be a finite number")
    @DecimalMin(value = "0.0", message = "Battery discharging time must be non-negative")
    private Double batteryDischargingTimeSeconds;

    @FiniteNumber(message = "Max downlink hint must be a finite number")
    @DecimalMin(value = "0.0", message = "Max downlink hint must be non-negative")
    private Double downlinkMaxMbps;

    private Boolean saveData;

    @FiniteNumber(message = "Device memory hint must be a finite number")
    @DecimalMin(value = "0.0", message = "Device memory hint must be non-negative")
    private Double deviceMemoryGb;

    @Min(value = 0, message = "Hardware concurrency must be non-negative")
    private Integer hardwareConcurrency;

    @FiniteNumber(message = "Probe download throughput must be a finite number")
    @DecimalMin(value = "0.0", message = "Probe download throughput must be non-negative")
    private Double probeDownloadMbps;

    @FiniteNumber(message = "Probe upload throughput must be a finite number")
    @DecimalMin(value = "0.0", message = "Probe upload throughput must be non-negative")
    private Double probeUploadMbps;

    @Size(max = 64, message = "Probe timestamp must not exceed 64 characters")
    private String probeMeasuredAt;

    @Size(max = 160, message = "Connection reason must not exceed 160 characters")
    private String connectionReason;

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public String getDeviceName() { return deviceName; }
    public void setDeviceName(String deviceName) { this.deviceName = deviceName; }
    public DevicePlatform getPlatform() { return platform; }
    public void setPlatform(DevicePlatform platform) { this.platform = platform; }
    public String getDeviceType() { return deviceType; }
    public void setDeviceType(String deviceType) { this.deviceType = deviceType; }
    public String getOsVersion() { return osVersion; }
    public void setOsVersion(String osVersion) { this.osVersion = osVersion; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public String getNetworkInterface() { return networkInterface; }
    public void setNetworkInterface(String networkInterface) { this.networkInterface = networkInterface; }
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
    public Double getBatteryLevel() { return batteryLevel; }
    public void setBatteryLevel(Double batteryLevel) { this.batteryLevel = batteryLevel; }
    public Boolean getCharging() { return charging; }
    public void setCharging(Boolean charging) { this.charging = charging; }
    public String getNetworkConnectivity() { return networkConnectivity; }
    public void setNetworkConnectivity(String networkConnectivity) { this.networkConnectivity = networkConnectivity; }
    public Double getBackendLatencyMs() { return backendLatencyMs; }
    public void setBackendLatencyMs(Double backendLatencyMs) { this.backendLatencyMs = backendLatencyMs; }
    public DeviceStatus getDeviceStatus() { return deviceStatus; }
    public void setDeviceStatus(DeviceStatus deviceStatus) { this.deviceStatus = deviceStatus; }
    public String getBrowserName() { return browserName; }
    public void setBrowserName(String browserName) { this.browserName = browserName; }
    public String getBrowserVersion() { return browserVersion; }
    public void setBrowserVersion(String browserVersion) { this.browserVersion = browserVersion; }
    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public List<String> getLanguages() { return languages; }
    public void setLanguages(List<String> languages) { this.languages = languages; }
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
}
