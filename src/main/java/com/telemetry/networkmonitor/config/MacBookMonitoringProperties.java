package com.telemetry.networkmonitor.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for real-time macOS telemetry collection on this MacBook.
 */
@Component
@ConfigurationProperties(prefix = "telemetry.macbook")
public class MacBookMonitoringProperties {

    public static final int MIN_PROBE_COUNT = 1;
    public static final int MAX_PROBE_COUNT = 10;
    public static final int MIN_PROBE_TIMEOUT_MS = 100;
    public static final int MAX_PROBE_TIMEOUT_MS = 5000;
    public static final long MAX_PROBE_COMMAND_TIMEOUT_MS = 30_000L;

    private String interfaceName = "en0";
    private long collectionIntervalMs = 10000L;
    private String deviceId = "";
    private String deviceName = "";
    private PacketLossProbe packetLossProbe = new PacketLossProbe();

    @PostConstruct
    public void validateConfiguration() {
        if (interfaceName == null || interfaceName.isBlank()) {
            throw new IllegalStateException("MacBook network interface name must not be blank");
        }
        if (collectionIntervalMs < 1000L) {
            throw new IllegalStateException("MacBook collection interval must be at least 1000 ms");
        }
        if (packetLossProbe == null) {
            throw new IllegalStateException("Packet loss probe configuration must not be null");
        }
        if (packetLossProbe.isEnabled()) {
            if (packetLossProbe.getTarget() == null || packetLossProbe.getTarget().isBlank()) {
                throw new IllegalStateException("Packet loss probe target must not be blank");
            }
            if (packetLossProbe.getCount() < MIN_PROBE_COUNT || packetLossProbe.getCount() > MAX_PROBE_COUNT) {
                throw new IllegalStateException(
                        "Packet loss probe count must be between " + MIN_PROBE_COUNT + " and " + MAX_PROBE_COUNT);
            }
            if (packetLossProbe.getTimeoutMs() < MIN_PROBE_TIMEOUT_MS
                    || packetLossProbe.getTimeoutMs() > MAX_PROBE_TIMEOUT_MS) {
                throw new IllegalStateException(
                        "Packet loss probe timeout must be between "
                                + MIN_PROBE_TIMEOUT_MS + " and " + MAX_PROBE_TIMEOUT_MS + " ms");
            }
        }
    }

    /**
     * Computes a bounded OS command timeout accommodating {@code ping} count, per-packet wait,
     * and macOS inter-packet intervals, capped at {@value #MAX_PROBE_COMMAND_TIMEOUT_MS} ms.
     */
    public long getEffectiveProbeCommandTimeoutMs() {
        long perPacketBudgetMs = packetLossProbe.getTimeoutMs() + 1000L;
        long totalMs = (long) packetLossProbe.getCount() * perPacketBudgetMs + 2000L;
        return Math.min(totalMs, MAX_PROBE_COMMAND_TIMEOUT_MS);
    }

    public String getInterfaceName() {
        return interfaceName;
    }

    public void setInterfaceName(String interfaceName) {
        this.interfaceName = interfaceName;
    }

    public long getCollectionIntervalMs() {
        return collectionIntervalMs;
    }

    public void setCollectionIntervalMs(long collectionIntervalMs) {
        this.collectionIntervalMs = collectionIntervalMs;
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

    public PacketLossProbe getPacketLossProbe() {
        return packetLossProbe;
    }

    public void setPacketLossProbe(PacketLossProbe packetLossProbe) {
        this.packetLossProbe = packetLossProbe;
    }

    /**
     * Settings for the independent ICMP connectivity probe used to measure packet loss.
     */
    public static class PacketLossProbe {

        private boolean enabled = true;
        private String target = "1.1.1.1";
        private int count = 3;
        private int timeoutMs = 1000;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getTarget() {
            return target;
        }

        public void setTarget(String target) {
            this.target = target;
        }

        public int getCount() {
            return count;
        }

        public void setCount(int count) {
            this.count = count;
        }

        public int getTimeoutMs() {
            return timeoutMs;
        }

        public void setTimeoutMs(int timeoutMs) {
            this.timeoutMs = timeoutMs;
        }
    }
}
