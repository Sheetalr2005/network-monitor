package com.telemetry.windows;

import com.telemetry.windows.SystemMetricsProvider.SystemMetricsSnapshot;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Collects Windows host telemetry using OSHI and Windows ICMP ping, returning structured
 * payloads compatible with {@code POST /api/devices/register} and {@code POST /api/telemetry}.
 */
public class WindowsTelemetryCollector {

    private final CollectorConfig config;
    private final SystemMetricsProvider metricsProvider;
    private final WindowsPingProbe pingProbe;
    private final LongSupplier nanoTimeSupplier;
    private final Clock clock;

    private CounterBaseline previousSample;

    public WindowsTelemetryCollector(CollectorConfig config) {
        this(
                config,
                new OshiWindowsMetricsProvider(),
                new WindowsPingProbe(),
                System::nanoTime,
                Clock.systemUTC());
    }

    public WindowsTelemetryCollector(
            CollectorConfig config,
            SystemMetricsProvider metricsProvider,
            WindowsPingProbe pingProbe,
            LongSupplier nanoTimeSupplier,
            Clock clock) {
        this.config = Objects.requireNonNull(config);
        this.metricsProvider = Objects.requireNonNull(metricsProvider);
        this.pingProbe = Objects.requireNonNull(pingProbe);
        this.nanoTimeSupplier = Objects.requireNonNull(nanoTimeSupplier);
        this.clock = Objects.requireNonNull(clock);
    }

    public synchronized Map<String, Object> collectTelemetryPayload() {
        SystemMetricsSnapshot sys = metricsProvider.sample(config.getInterfaceName());
        String deviceName = resolveDeviceName(sys.hostname());
        String deviceId = resolveDeviceId(deviceName);
        Instant timestamp = clock.instant();

        BandwidthResult bandwidth = computeBandwidth(sys);
        Double packetLoss = (sys.interfaceConnected() && config.isPingEnabled())
                ? pingProbe.measurePacketLoss(config.getPingTarget(), config.getPingCount(), config.getPingTimeoutMs())
                : null;
        String deviceStatus = resolveStatus(sys.interfaceConnected(), packetLoss);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("deviceId", deviceId);
        payload.put("deviceName", deviceName);
        payload.put("platform", "WINDOWS");
        payload.put("deviceType", "LAPTOP");
        payload.put("osVersion", sys.osVersion());
        payload.put("ipAddress", sys.ipv4Address());
        payload.put("networkInterface", sys.networkInterface());
        payload.put("timestamp", timestamp.toString());
        payload.put("cpuUsage", sys.cpuUsage());
        payload.put("memoryUsage", sys.memoryUsage());
        payload.put("uploadBandwidthMbps", bandwidth.uploadMbps());
        payload.put("downloadBandwidthMbps", bandwidth.downloadMbps());
        payload.put("networkBandwidth", bandwidth.totalMbps());
        payload.put("packetLoss", packetLoss);
        payload.put("networkConnectivity", sys.interfaceConnected() ? "WIFI_OR_LAN" : "NONE");
        payload.put("deviceStatus", deviceStatus);
        return payload;
    }

    public synchronized Map<String, Object> buildRegistrationPayload(Map<String, Object> telemetrySample) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("deviceId", telemetrySample.get("deviceId"));
        payload.put("deviceName", telemetrySample.get("deviceName"));
        payload.put("platform", "WINDOWS");
        payload.put("deviceType", "LAPTOP");
        payload.put("osVersion", telemetrySample.get("osVersion"));
        payload.put("ipAddress", telemetrySample.get("ipAddress"));
        payload.put("networkInterface", telemetrySample.get("networkInterface"));
        return payload;
    }

    private BandwidthResult computeBandwidth(SystemMetricsSnapshot sys) {
        if (!sys.interfaceConnected()) {
            previousSample = null;
            return new BandwidthResult(null, null, null);
        }

        long nowNanos = nanoTimeSupplier.getAsLong();
        CounterBaseline prev = previousSample;
        previousSample = new CounterBaseline(sys.bytesRecv(), sys.bytesSent(), nowNanos);

        if (prev == null) {
            return new BandwidthResult(null, null, null);
        }

        long deltaNanos = nowNanos - prev.timestampNanos();
        long deltaRecv = sys.bytesRecv() - prev.bytesRecv();
        long deltaSent = sys.bytesSent() - prev.bytesSent();

        if (deltaNanos <= 0L || deltaRecv < 0L || deltaSent < 0L) {
            return new BandwidthResult(null, null, null);
        }

        double elapsedSeconds = deltaNanos / 1_000_000_000.0;
        double downloadMbps = round2((deltaRecv * 8.0) / (elapsedSeconds * 1_000_000.0));
        double uploadMbps = round2((deltaSent * 8.0) / (elapsedSeconds * 1_000_000.0));
        double totalMbps = round2(downloadMbps + uploadMbps);
        return new BandwidthResult(uploadMbps, downloadMbps, totalMbps);
    }

    private String resolveDeviceName(String hostname) {
        if (config.getDeviceName() != null && !config.getDeviceName().isBlank()) {
            return config.getDeviceName();
        }
        return (hostname == null || hostname.isBlank()) ? "Windows-Laptop" : hostname.trim();
    }

    private String resolveDeviceId(String deviceName) {
        String source = (config.getDeviceId() != null && !config.getDeviceId().isBlank())
                ? config.getDeviceId()
                : deviceName;
        String sanitized = source.toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9_-]", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+|-+$", "");
        if (sanitized.isEmpty()) {
            return "WINDOWS-LAPTOP";
        }
        return sanitized.length() > 64 ? sanitized.substring(0, 64) : sanitized;
    }

    private static String resolveStatus(boolean connected, Double packetLoss) {
        if (!connected) {
            return "OFFLINE";
        }
        if (packetLoss != null && packetLoss > 0.0) {
            return "DEGRADED";
        }
        return "ONLINE";
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record CounterBaseline(long bytesRecv, long bytesSent, long timestampNanos) {
    }

    private record BandwidthResult(Double uploadMbps, Double downloadMbps, Double totalMbps) {
    }
}
