package com.telemetry.windows;

/**
 * Abstraction over system/OSHI sampling for deterministic unit testing.
 */
public interface SystemMetricsProvider {

    SystemMetricsSnapshot sample(String preferredInterface);

    record SystemMetricsSnapshot(
            String hostname,
            String osVersion,
            Double cpuUsage,
            Double memoryUsage,
            boolean interfaceConnected,
            String networkInterface,
            String ipv4Address,
            long bytesRecv,
            long bytesSent) {
    }
}
