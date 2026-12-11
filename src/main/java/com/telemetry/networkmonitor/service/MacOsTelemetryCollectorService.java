package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.config.MacBookMonitoringProperties;
import com.telemetry.networkmonitor.model.DevicePlatform;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Collects real-time telemetry exclusively from a local MacBook host.
 * Combines {@code netstat -ibn -I <iface>} link counters with a {@code nettop} external-interface
 * fallback when macOS Network Extensions freeze {@code netstat} inbound byte counters.
 */
@Service
public class MacOsTelemetryCollectorService {

    private static final Logger log = LoggerFactory.getLogger(MacOsTelemetryCollectorService.class);

    private static final String DISCONNECTED_IPV4 = "0.0.0.0";
    private static final String DEFAULT_HOSTNAME = "macbook-local";
    private static final String DEFAULT_DEVICE_ID = "MACBOOK-LOCAL";
    static final int MAX_DEVICE_NAME_LENGTH = 128;
    static final int MAX_DEVICE_ID_LENGTH = 64;
    private static final long NETTOP_TIMEOUT_MS = 2000L;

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
    private NettopCounterSample previousNettopSample;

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

    public MacOsTelemetryCollectorService(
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
        record.setPlatform(DevicePlatform.MACOS);
        record.setDeviceType("MACBOOK");
        record.setOsVersion(resolveMacOsVersion());
        record.setNetworkInterface(properties.getInterfaceName());
        record.setNetworkConnectivity(interfaceState.connected() ? "WIFI_OR_LAN" : "NONE");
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
            previousNettopSample = null;
            return BandwidthMetrics.unavailable();
        }

        CommandResult netstatResult = commandExecutor.execute(List.of("netstat", "-ibn", "-I", interfaceName));
        CounterPair netstatCounters = (netstatResult.success() && !netstatResult.output().isBlank())
                ? parseNetstatLinkCounters(netstatResult.output(), interfaceName)
                : null;

        Map<String, CounterPair> nettopCounters = collectNettopCounters();

        long nowNanos = nanoTimeSupplier.getAsLong();

        NetworkCounterSample prevNetstat = previousNetworkSample;
        if (netstatCounters != null) {
            previousNetworkSample = new NetworkCounterSample(netstatCounters.ibytes(), netstatCounters.obytes(), nowNanos);
        } else {
            previousNetworkSample = null;
        }

        NettopCounterSample prevNettop = previousNettopSample;
        if (nettopCounters != null) {
            previousNettopSample = new NettopCounterSample(nettopCounters, nowNanos);
        } else {
            previousNettopSample = null;
        }

        Long netstatDeltaIbytes = null;
        Long netstatDeltaObytes = null;
        long netstatDeltaNanos = -1L;

        if (netstatCounters != null && prevNetstat != null) {
            netstatDeltaNanos = nowNanos - prevNetstat.timestampNanos();
            long dIn = netstatCounters.ibytes() - prevNetstat.ibytes();
            long dOut = netstatCounters.obytes() - prevNetstat.obytes();
            if (netstatDeltaNanos <= 0L || dIn < 0L || dOut < 0L) {
                return BandwidthMetrics.unavailable();
            }
            netstatDeltaIbytes = dIn;
            netstatDeltaObytes = dOut;
        }

        Long nettopDeltaIbytes = null;
        Long nettopDeltaObytes = null;
        long nettopDeltaNanos = -1L;

        if (nettopCounters != null && prevNettop != null) {
            nettopDeltaNanos = nowNanos - prevNettop.timestampNanos();
            if (nettopDeltaNanos > 0L) {
                CounterPair delta = computeNettopDelta(prevNettop.perProcessCounters(), nettopCounters);
                nettopDeltaIbytes = delta.ibytes();
                nettopDeltaObytes = delta.obytes();
            }
        }

        if (netstatDeltaIbytes == null && nettopDeltaIbytes == null) {
            return BandwidthMetrics.unavailable();
        }

        long effectiveDeltaNanos = netstatDeltaNanos > 0L ? netstatDeltaNanos : nettopDeltaNanos;
        if (effectiveDeltaNanos <= 0L) {
            return BandwidthMetrics.unavailable();
        }

        long finalDeltaIbytes = chooseEffectiveDelta(netstatDeltaIbytes, nettopDeltaIbytes);
        long finalDeltaObytes = chooseEffectiveDelta(netstatDeltaObytes, nettopDeltaObytes);

        double elapsedSeconds = effectiveDeltaNanos / 1_000_000_000.0;
        double downloadMbps = round2((finalDeltaIbytes * 8.0) / (elapsedSeconds * 1_000_000.0));
        double uploadMbps = round2((finalDeltaObytes * 8.0) / (elapsedSeconds * 1_000_000.0));
        double totalMbps = round2(downloadMbps + uploadMbps);
        return new BandwidthMetrics(uploadMbps, downloadMbps, totalMbps);
    }

    private static long chooseEffectiveDelta(Long primaryDelta, Long fallbackDelta) {
        if (primaryDelta != null && primaryDelta > 0L) {
            return primaryDelta;
        }
        if (fallbackDelta != null && fallbackDelta > 0L) {
            return fallbackDelta;
        }
        return primaryDelta != null ? primaryDelta : (fallbackDelta != null ? fallbackDelta : 0L);
    }

    private Map<String, CounterPair> collectNettopCounters() {
        CommandResult result = commandExecutor.execute(
                List.of("nettop", "-P", "-L", "1", "-n", "-t", "external", "-J", "bytes_in,bytes_out"),
                NETTOP_TIMEOUT_MS);
        if (!result.success() || result.output().isBlank()) {
            return null;
        }
        return parseNettopCounters(result.output());
    }

    /**
     * Parses CSV rows from {@code nettop -P -L 1 -n -t external -J bytes_in,bytes_out}
     * formatted as {@code process.pid,bytes_in,bytes_out,}.
     */
    static Map<String, CounterPair> parseNettopCounters(String output) {
        Map<String, CounterPair> counters = new HashMap<>();
        String[] lines = output.split("\\R");
        int bytesInCol = -1;
        int bytesOutCol = -1;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] tokens = line.split(",");
            if (bytesInCol < 0) {
                for (int i = 0; i < tokens.length; i++) {
                    String col = tokens[i].trim();
                    if ("bytes_in".equals(col)) {
                        bytesInCol = i;
                    } else if ("bytes_out".equals(col)) {
                        bytesOutCol = i;
                    }
                }
                continue;
            }
            if (tokens.length <= Math.max(bytesInCol, bytesOutCol)) {
                continue;
            }
            String processKey = tokens[0].trim();
            if (processKey.isEmpty()) {
                continue;
            }
            Long bytesIn = parseNonNegativeLong(tokens[bytesInCol].trim());
            Long bytesOut = parseNonNegativeLong(tokens[bytesOutCol].trim());
            if (bytesIn != null && bytesOut != null) {
                counters.put(processKey, new CounterPair(bytesIn, bytesOut));
            }
        }
        return counters.isEmpty() ? null : counters;
    }

    private static CounterPair computeNettopDelta(
            Map<String, CounterPair> previous,
            Map<String, CounterPair> current) {
        long deltaIn = 0L;
        long deltaOut = 0L;
        for (Map.Entry<String, CounterPair> entry : current.entrySet()) {
            CounterPair curr = entry.getValue();
            CounterPair prev = previous.get(entry.getKey());
            if (prev == null) {
                deltaIn += curr.ibytes();
                deltaOut += curr.obytes();
            } else {
                deltaIn += curr.ibytes() >= prev.ibytes()
                        ? curr.ibytes() - prev.ibytes()
                        : curr.ibytes();
                deltaOut += curr.obytes() >= prev.obytes()
                        ? curr.obytes() - prev.obytes()
                        : curr.obytes();
            }
        }
        return new CounterPair(deltaIn, deltaOut);
    }

    /**
     * Parses cumulative {@code Ibytes} and {@code Obytes} from the {@code <Link#} row of
     * {@code netstat -ibn -I <interfaceName>} using header column alignment.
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
        String configuredName = properties.getDeviceName();
        if (configuredName != null && !configuredName.isBlank()) {
            return configuredName.trim();
        }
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

    private static String resolveMacOsVersion() {
        String name = System.getProperty("os.name", "macOS");
        String version = System.getProperty("os.version", "");
        return version.isBlank() ? name : name + " " + version;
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

    record CounterPair(long ibytes, long obytes) {
    }

    private record NetworkCounterSample(long ibytes, long obytes, long timestampNanos) {
    }

    private record NettopCounterSample(Map<String, CounterPair> perProcessCounters, long timestampNanos) {
    }

    private record BandwidthMetrics(Double uploadMbps, Double downloadMbps, Double totalMbps) {
        static BandwidthMetrics unavailable() {
            return new BandwidthMetrics(null, null, null);
        }
    }
}
