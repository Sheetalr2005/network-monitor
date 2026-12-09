package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.config.MacBookMonitoringProperties;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.service.SystemCommandExecutor.CommandResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Collects real-time telemetry exclusively from the local MacBook host.
 */
@Service
public class MacOsTelemetryCollectorService {

    private static final Logger log = LoggerFactory.getLogger(MacOsTelemetryCollectorService.class);

    private static final String DISCONNECTED_IPV4 = "0.0.0.0";
    private static final String DEFAULT_HOSTNAME = "macbook-local";
    private static final String DEFAULT_DEVICE_ID = "MACBOOK-LOCAL";
    static final int MAX_DEVICE_NAME_LENGTH = 128;
    static final int MAX_DEVICE_ID_LENGTH = 64;

    private static final Pattern PAGE_SIZE_PATTERN = Pattern.compile("page size of (\\d+) bytes");
    private static final Pattern VM_ACTIVE_PATTERN = Pattern.compile("Pages active:\\s+(\\d+)\\.");
    private static final Pattern VM_WIRED_PATTERN = Pattern.compile("Pages wired down:\\s+(\\d+)\\.");
    private static final Pattern VM_COMPRESSED_PATTERN = Pattern.compile("Pages occupied by compressor:\\s+(\\d+)\\.");
    private static final Pattern IFCONFIG_IPV4_PATTERN = Pattern.compile("(?m)^\\s*inet\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)\\b");
    private static final Pattern IFCONFIG_FLAGS_PATTERN = Pattern.compile("flags=\\d+<([^>]+)>");
    private static final Pattern IFCONFIG_STATUS_PATTERN = Pattern.compile("(?m)^\\s*status:\\s+(\\S+)");
    private static final Pattern PING_LOSS_PATTERN = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)%\\s+packet loss");

    private final MacBookMonitoringProperties properties;
    private final SystemCommandExecutor commandExecutor;
    private final DoubleSupplier cpuLoadSupplier;
    private final LongSupplier nanoTimeSupplier;
    private final Supplier<String> hostnameSupplier;
    private final Clock clock;

    private NetworkCounterSample previousNetworkSample;

    @Autowired
    public MacOsTelemetryCollectorService(
            MacBookMonitoringProperties properties,
            SystemCommandExecutor commandExecutor) {
        this(
                properties,
                commandExecutor,
                readSystemCpuLoadSupplier(),
                System::nanoTime,
                defaultHostnameSupplier(commandExecutor),
                Clock.systemUTC());
    }

    MacOsTelemetryCollectorService(
            MacBookMonitoringProperties properties,
            SystemCommandExecutor commandExecutor,
            DoubleSupplier cpuLoadSupplier,
            LongSupplier nanoTimeSupplier,
            Supplier<String> hostnameSupplier,
            Clock clock) {
        this.properties = Objects.requireNonNull(properties, "MacBookMonitoringProperties must not be null");
        this.commandExecutor = Objects.requireNonNull(commandExecutor, "SystemCommandExecutor must not be null");
        this.cpuLoadSupplier = Objects.requireNonNull(cpuLoadSupplier, "CPU load supplier must not be null");
        this.nanoTimeSupplier = Objects.requireNonNull(nanoTimeSupplier, "Nano time supplier must not be null");
        this.hostnameSupplier = Objects.requireNonNull(hostnameSupplier, "Hostname supplier must not be null");
        this.clock = Objects.requireNonNull(clock, "Clock must not be null");
    }

    /**
     * Collects a live telemetry snapshot for the local MacBook.
     */
    public synchronized TelemetryRecord collectSnapshot() {
        String deviceName = resolveDeviceName();
        String deviceId = resolveDeviceId(deviceName);
        Instant timestamp = clock.instant();

        Double cpuUsage = collectCpuUsage();
        Double memoryUsage = collectMemoryUsage();
        InterfaceState interfaceState = collectInterfaceState(properties.getInterfaceName());
        BandwidthMetrics bandwidth = collectBandwidthMetrics(properties.getInterfaceName(), interfaceState.connected());
        Double packetLoss = collectPacketLoss(interfaceState.connected());
        DeviceStatus status = resolveDeviceStatus(interfaceState.connected(), packetLoss);

        TelemetryRecord record = new TelemetryRecord(
                deviceId,
                deviceName,
                interfaceState.ipv4Address(),
                timestamp,
                cpuUsage,
                memoryUsage,
                bandwidth.totalMbps(),
                packetLoss,
                status);
        record.setUploadBandwidthMbps(bandwidth.uploadMbps());
        record.setDownloadBandwidthMbps(bandwidth.downloadMbps());
        return record;
    }

    private Double collectCpuUsage() {
        try {
            double rawLoad = cpuLoadSupplier.getAsDouble();
            if (!Double.isFinite(rawLoad) || rawLoad < 0.0) {
                return null;
            }
            return round2(clamp(rawLoad * 100.0, 0.0, 100.0));
        } catch (RuntimeException ex) {
            log.debug("Failed to read CPU load: {}", ex.getMessage());
            return null;
        }
    }

    private Double collectMemoryUsage() {
        CommandResult memSizeResult = commandExecutor.execute(List.of("sysctl", "-n", "hw.memsize"));
        CommandResult vmStatResult = commandExecutor.execute(List.of("vm_stat"));
        if (!memSizeResult.success() || !vmStatResult.success()) {
            return null;
        }

        Long totalBytes = parsePositiveLong(memSizeResult.output().trim());
        if (totalBytes == null) {
            return null;
        }

        String vmOutput = vmStatResult.output();
        Long pageSize = extractMatchedLong(PAGE_SIZE_PATTERN, vmOutput);
        Long activePages = extractMatchedLong(VM_ACTIVE_PATTERN, vmOutput);
        Long wiredPages = extractMatchedLong(VM_WIRED_PATTERN, vmOutput);
        Long compressedPages = extractMatchedLong(VM_COMPRESSED_PATTERN, vmOutput);

        if (pageSize == null || pageSize <= 0 || activePages == null || wiredPages == null || compressedPages == null) {
            return null;
        }

        double usedBytes = (double) (activePages + wiredPages + compressedPages) * pageSize;
        return round2(clamp((usedBytes / totalBytes) * 100.0, 0.0, 100.0));
    }

    private InterfaceState collectInterfaceState(String interfaceName) {
        CommandResult result = commandExecutor.execute(List.of("ifconfig", interfaceName));
        if (!result.success() || result.output().isBlank()) {
            return new InterfaceState(false, DISCONNECTED_IPV4);
        }

        String output = result.output();
        Matcher flagsMatcher = IFCONFIG_FLAGS_PATTERN.matcher(output);
        boolean upAndRunning = false;
        if (flagsMatcher.find()) {
            String flags = flagsMatcher.group(1);
            upAndRunning = flags.contains("UP") && flags.contains("RUNNING");
        }

        Matcher statusMatcher = IFCONFIG_STATUS_PATTERN.matcher(output);
        boolean statusActive = statusMatcher.find() && "active".equalsIgnoreCase(statusMatcher.group(1));

        Matcher ipMatcher = IFCONFIG_IPV4_PATTERN.matcher(output);
        String ipv4 = null;
        while (ipMatcher.find()) {
            String candidate = ipMatcher.group(1);
            if (!"127.0.0.1".equals(candidate)) {
                ipv4 = candidate;
                break;
            }
        }

        boolean connected = upAndRunning && statusActive && ipv4 != null;
        return new InterfaceState(connected, connected ? ipv4 : DISCONNECTED_IPV4);
    }

    private BandwidthMetrics collectBandwidthMetrics(String interfaceName, boolean interfaceConnected) {
        if (!interfaceConnected) {
            previousNetworkSample = null;
            return BandwidthMetrics.unavailable();
        }

        CommandResult result = commandExecutor.execute(List.of("netstat", "-ibn", "-I", interfaceName));
        if (!result.success() || result.output().isBlank()) {
            previousNetworkSample = null;
            return BandwidthMetrics.unavailable();
        }

        CounterPair counters = parseNetstatLinkCounters(result.output(), interfaceName);
        if (counters == null) {
            previousNetworkSample = null;
            return BandwidthMetrics.unavailable();
        }

        long nowNanos = nanoTimeSupplier.getAsLong();
        NetworkCounterSample previous = previousNetworkSample;
        previousNetworkSample = new NetworkCounterSample(counters.ibytes(), counters.obytes(), nowNanos);

        if (previous == null) {
            return BandwidthMetrics.unavailable();
        }

        long deltaNanos = nowNanos - previous.timestampNanos();
        long deltaIbytes = counters.ibytes() - previous.ibytes();
        long deltaObytes = counters.obytes() - previous.obytes();

        if (deltaNanos <= 0L || deltaIbytes < 0L || deltaObytes < 0L) {
            return BandwidthMetrics.unavailable();
        }

        double elapsedSeconds = deltaNanos / 1_000_000_000.0;
        double downloadMbps = round2((deltaIbytes * 8.0) / (elapsedSeconds * 1_000_000.0));
        double uploadMbps = round2((deltaObytes * 8.0) / (elapsedSeconds * 1_000_000.0));
        double totalMbps = round2(downloadMbps + uploadMbps);
        return new BandwidthMetrics(uploadMbps, downloadMbps, totalMbps);
    }

    /**
     * Parses cumulative {@code Ibytes} and {@code Obytes} from the {@code <Link#} row of
     * {@code netstat -ibn -I <interfaceName>} using header column alignment.
     * <p>
     * Limitation: This header-aligned token lookup assumes the {@code <Link#} row includes an
     * {@code Address} token (true for Wi-Fi/Ethernet interfaces like {@code en0}). Virtual or
     * link-addressless interfaces (e.g., {@code lo0}, {@code utun*}) omit the {@code Address}
     * token and are intentionally outside the scope of Phase 1 {@code en0} monitoring.
     */
    private CounterPair parseNetstatLinkCounters(String output, String interfaceName) {
        String[] lines = output.split("\\R");
        int nameCol = -1;
        int networkCol = -1;
        int ibytesCol = -1;
        int obytesCol = -1;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] tokens = line.split("\\s+");
            if (nameCol < 0) {
                for (int i = 0; i < tokens.length; i++) {
                    switch (tokens[i]) {
                        case "Name" -> nameCol = i;
                        case "Network" -> networkCol = i;
                        case "Ibytes" -> ibytesCol = i;
                        case "Obytes" -> obytesCol = i;
                        default -> {
                        }
                    }
                }
                continue;
            }

            if (tokens.length <= Math.max(Math.max(nameCol, networkCol), Math.max(ibytesCol, obytesCol))) {
                continue;
            }
            if (interfaceName.equals(tokens[nameCol]) && tokens[networkCol].startsWith("<Link#")) {
                Long ibytes = parseNonNegativeLong(tokens[ibytesCol]);
                Long obytes = parseNonNegativeLong(tokens[obytesCol]);
                if (ibytes != null && obytes != null) {
                    return new CounterPair(ibytes, obytes);
                }
            }
        }
        return null;
    }

    private Double collectPacketLoss(boolean interfaceConnected) {
        MacBookMonitoringProperties.PacketLossProbe probe = properties.getPacketLossProbe();
        if (!interfaceConnected || !probe.isEnabled()) {
            return null;
        }

        CommandResult result = commandExecutor.execute(
                List.of(
                        "ping",
                        "-c", String.valueOf(probe.getCount()),
                        "-W", String.valueOf(probe.getTimeoutMs()),
                        probe.getTarget()),
                properties.getEffectiveProbeCommandTimeoutMs());

        String output = result.output();
        if (output.isBlank()
                || output.contains("Operation not permitted")
                || output.contains("Permission denied")
                || output.contains("Unknown host")
                || output.contains("cannot resolve")) {
            return null;
        }

        Matcher lossMatcher = PING_LOSS_PATTERN.matcher(output);
        if (!lossMatcher.find()) {
            return null;
        }

        try {
            double loss = Double.parseDouble(lossMatcher.group(1));
            if (!Double.isFinite(loss)) {
                return null;
            }
            return round2(clamp(loss, 0.0, 100.0));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private DeviceStatus resolveDeviceStatus(boolean interfaceConnected, Double packetLoss) {
        if (!interfaceConnected) {
            return DeviceStatus.OFFLINE;
        }
        if (packetLoss != null && packetLoss > 0.0) {
            return DeviceStatus.DEGRADED;
        }
        return DeviceStatus.ONLINE;
    }

    private String resolveDeviceName() {
        String raw = hostnameSupplier.get();
        if (raw == null || raw.isBlank()) {
            return DEFAULT_HOSTNAME;
        }
        String trimmed = raw.trim();
        if (trimmed.toLowerCase(Locale.ROOT).endsWith(".local")) {
            trimmed = trimmed.substring(0, trimmed.length() - ".local".length()).trim();
        }
        if (trimmed.isBlank()) {
            return DEFAULT_HOSTNAME;
        }
        if (trimmed.length() > MAX_DEVICE_NAME_LENGTH) {
            trimmed = trimmed.substring(0, MAX_DEVICE_NAME_LENGTH).trim();
        }
        return trimmed.isBlank() ? DEFAULT_HOSTNAME : trimmed;
    }

    private String resolveDeviceId(String deviceName) {
        String configured = properties.getDeviceId();
        String source = (configured != null && !configured.isBlank())
                ? configured.trim()
                : deviceName;

        String sanitized = source.toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9_-]", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+|-+$", "");

        if (sanitized.isEmpty()) {
            return DEFAULT_DEVICE_ID;
        }
        return sanitized.length() > MAX_DEVICE_ID_LENGTH ? sanitized.substring(0, MAX_DEVICE_ID_LENGTH) : sanitized;
    }

    private static DoubleSupplier readSystemCpuLoadSupplier() {
        var bean = ManagementFactory.getOperatingSystemMXBean();
        if (bean instanceof com.sun.management.OperatingSystemMXBean sunBean) {
            return sunBean::getCpuLoad;
        }
        return () -> -1.0;
    }

    private static Supplier<String> defaultHostnameSupplier(SystemCommandExecutor executor) {
        return () -> {
            try {
                String hostName = InetAddress.getLocalHost().getHostName();
                if (hostName != null && !hostName.isBlank()) {
                    return hostName;
                }
            } catch (UnknownHostException ignored) {
                // Fall back to OS hostname command below.
            }
            CommandResult result = executor.execute(List.of("hostname"));
            return result.success() ? result.output().trim() : DEFAULT_HOSTNAME;
        };
    }

    private static Long extractMatchedLong(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? parseNonNegativeLong(matcher.group(1)) : null;
    }

    private static Long parsePositiveLong(String value) {
        Long parsed = parseNonNegativeLong(value);
        return (parsed != null && parsed > 0L) ? parsed : null;
    }

    private static Long parseNonNegativeLong(String value) {
        try {
            long parsed = Long.parseLong(value);
            return parsed >= 0L ? parsed : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record InterfaceState(boolean connected, String ipv4Address) {
    }

    private record CounterPair(long ibytes, long obytes) {
    }

    private record NetworkCounterSample(long ibytes, long obytes, long timestampNanos) {
    }

    private record BandwidthMetrics(Double uploadMbps, Double downloadMbps, Double totalMbps) {
        static BandwidthMetrics unavailable() {
            return new BandwidthMetrics(null, null, null);
        }
    }
}
