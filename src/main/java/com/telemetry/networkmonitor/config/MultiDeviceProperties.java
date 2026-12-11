package com.telemetry.networkmonitor.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties governing multi-device registry lifecycle and offline timeouts.
 */
@Component
@ConfigurationProperties(prefix = "telemetry.device")
public class MultiDeviceProperties {

    private long offlineTimeoutMs = 35_000L;

    @PostConstruct
    public void validate() {
        if (offlineTimeoutMs < 1000L) {
            throw new IllegalStateException("telemetry.device.offline-timeout-ms must be at least 1000 ms");
        }
    }

    public long getOfflineTimeoutMs() {
        return offlineTimeoutMs;
    }

    public void setOfflineTimeoutMs(long offlineTimeoutMs) {
        this.offlineTimeoutMs = offlineTimeoutMs;
    }
}
