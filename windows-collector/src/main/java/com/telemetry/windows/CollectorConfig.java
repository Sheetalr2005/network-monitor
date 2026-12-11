package com.telemetry.windows;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Runtime configuration for the standalone Windows OSHI telemetry agent.
 */
public final class CollectorConfig {

    private final String serverUrl;
    private final String agentToken;
    private final String deviceId;
    private final String deviceName;
    private final String interfaceName;
    private final long collectionIntervalMs;
    private final boolean pingEnabled;
    private final String pingTarget;
    private final int pingCount;
    private final int pingTimeoutMs;

    public CollectorConfig(
            String serverUrl,
            String agentToken,
            String deviceId,
            String deviceName,
            String interfaceName,
            long collectionIntervalMs,
            boolean pingEnabled,
            String pingTarget,
            int pingCount,
            int pingTimeoutMs) {
        if (serverUrl == null || serverUrl.isBlank()) {
            throw new IllegalArgumentException("serverUrl must not be blank (pass --server-url=http://<LAN_IP>:8081)");
        }
        if (agentToken == null || agentToken.isBlank()) {
            throw new IllegalArgumentException("agentToken must not be blank (pass --token=<AGENT_TOKEN>)");
        }
        if (collectionIntervalMs < 1000L) {
            throw new IllegalArgumentException("collectionIntervalMs must be at least 1000 ms");
        }
        String trimmedUrl = serverUrl.trim();
        this.serverUrl = trimmedUrl.endsWith("/") ? trimmedUrl.substring(0, trimmedUrl.length() - 1) : trimmedUrl;
        this.agentToken = agentToken.trim();
        this.deviceId = normalizeOptional(deviceId);
        this.deviceName = normalizeOptional(deviceName);
        this.interfaceName = normalizeOptional(interfaceName);
        this.collectionIntervalMs = collectionIntervalMs;
        this.pingEnabled = pingEnabled;
        this.pingTarget = (pingTarget == null || pingTarget.isBlank()) ? "1.1.1.1" : pingTarget.trim();
        this.pingCount = Math.max(1, Math.min(10, pingCount));
        this.pingTimeoutMs = Math.max(200, Math.min(5000, pingTimeoutMs));
    }

    public static CollectorConfig fromArgsAndEnv(String[] args) throws IOException {
        Map<String, String> cli = parseArgs(args);
        Properties fileProps = new Properties();
        String configPath = cli.get("config");
        if (configPath != null && !configPath.isBlank()) {
            try (InputStream in = Files.newInputStream(Path.of(configPath))) {
                fileProps.load(in);
            }
        }

        String serverUrl = firstNonBlank(
                cli.get("server-url"),
                System.getenv("TELEMETRY_SERVER_URL"),
                fileProps.getProperty("server.url"));
        String token = firstNonBlank(
                cli.get("token"),
                System.getenv("TELEMETRY_AGENT_TOKEN"),
                fileProps.getProperty("agent.token"));
        String deviceId = firstNonBlank(
                cli.get("device-id"),
                System.getenv("WINDOWS_DEVICE_ID"),
                fileProps.getProperty("device.id"));
        String deviceName = firstNonBlank(
                cli.get("device-name"),
                System.getenv("WINDOWS_DEVICE_NAME"),
                fileProps.getProperty("device.name"));
        String iface = firstNonBlank(
                cli.get("interface"),
                System.getenv("WINDOWS_INTERFACE_NAME"),
                fileProps.getProperty("interface.name"));
        long intervalMs = parseLongOrDefault(
                firstNonBlank(cli.get("interval-ms"), fileProps.getProperty("collection.interval.ms")),
                10_000L);
        boolean pingEnabled = !"false".equalsIgnoreCase(
                firstNonBlank(cli.get("ping-enabled"), fileProps.getProperty("ping.enabled")));
        String pingTarget = firstNonBlank(cli.get("ping-target"), fileProps.getProperty("ping.target"), "1.1.1.1");
        int pingCount = (int) parseLongOrDefault(
                firstNonBlank(cli.get("ping-count"), fileProps.getProperty("ping.count")),
                3L);
        int pingTimeoutMs = (int) parseLongOrDefault(
                firstNonBlank(cli.get("ping-timeout-ms"), fileProps.getProperty("ping.timeout.ms")),
                1000L);

        return new CollectorConfig(
                serverUrl,
                token,
                deviceId,
                deviceName,
                iface,
                intervalMs,
                pingEnabled,
                pingTarget,
                pingCount,
                pingTimeoutMs);
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> map = new HashMap<>();
        if (args == null) {
            return map;
        }
        for (String arg : args) {
            if (arg != null && arg.startsWith("--") && arg.contains("=")) {
                int eq = arg.indexOf('=');
                String key = arg.substring(2, eq).trim();
                String value = arg.substring(eq + 1).trim();
                map.put(key, value);
            }
        }
        return map;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private static long parseLongOrDefault(String value, long fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return Long.parseLong(value.trim());
    }

    private static String normalizeOptional(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    public String getServerUrl() {
        return serverUrl;
    }

    public String getAgentToken() {
        return agentToken;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public String getInterfaceName() {
        return interfaceName;
    }

    public long getCollectionIntervalMs() {
        return collectionIntervalMs;
    }

    public boolean isPingEnabled() {
        return pingEnabled;
    }

    public String getPingTarget() {
        return pingTarget;
    }

    public int getPingCount() {
        return pingCount;
    }

    public int getPingTimeoutMs() {
        return pingTimeoutMs;
    }
}
