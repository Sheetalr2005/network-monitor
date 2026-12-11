package com.telemetry.networkmonitor.dto;

import com.telemetry.networkmonitor.model.DevicePlatform;

import java.time.Instant;

/**
 * Response payload returned after registering or disconnecting a monitored device.
 */
public record DeviceRegistrationResponse(
        String deviceId,
        String deviceName,
        DevicePlatform platform,
        String deviceType,
        String osVersion,
        String ipAddress,
        boolean connected,
        Instant registeredAt,
        Instant lastSeen,
        String message) {
}
