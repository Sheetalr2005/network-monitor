package com.telemetry.networkmonitor.exception;

/**
 * Thrown when a requested network device ID does not exist in the current telemetry dataset.
 */
public class DeviceNotFoundException extends RuntimeException {

    private final String deviceId;

    public DeviceNotFoundException(String deviceId) {
        super("Device not found with ID: " + deviceId);
        this.deviceId = deviceId;
    }

    public String getDeviceId() {
        return deviceId;
    }
}
