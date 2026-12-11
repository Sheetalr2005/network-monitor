package com.telemetry.networkmonitor.dto;

import com.telemetry.networkmonitor.model.DevicePlatform;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request payload for registering or reconnecting a monitored device via {@code POST /api/devices/register}.
 */
public class DeviceRegistrationRequest {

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

    public DevicePlatform getPlatform() {
        return platform;
    }

    public void setPlatform(DevicePlatform platform) {
        this.platform = platform;
    }

    public String getDeviceType() {
        return deviceType;
    }

    public void setDeviceType(String deviceType) {
        this.deviceType = deviceType;
    }

    public String getOsVersion() {
        return osVersion;
    }

    public void setOsVersion(String osVersion) {
        this.osVersion = osVersion;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public String getNetworkInterface() {
        return networkInterface;
    }

    public void setNetworkInterface(String networkInterface) {
        this.networkInterface = networkInterface;
    }
}
