package com.telemetry.windows;

import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.hardware.NetworkIF;
import oshi.software.os.OperatingSystem;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Reads cross-platform system and network metrics using OSHI (no macOS shell commands).
 */
public class OshiWindowsMetricsProvider implements SystemMetricsProvider {

    private final SystemInfo systemInfo;
    private final CentralProcessor processor;
    private final GlobalMemory memory;
    private final OperatingSystem operatingSystem;
    private long[] previousCpuTicks;

    public OshiWindowsMetricsProvider() {
        this.systemInfo = new SystemInfo();
        HardwareAbstractionLayer hal = systemInfo.getHardware();
        this.processor = hal.getProcessor();
        this.memory = hal.getMemory();
        this.operatingSystem = systemInfo.getOperatingSystem();
        this.previousCpuTicks = processor.getSystemCpuLoadTicks();
    }

    @Override
    public synchronized SystemMetricsSnapshot sample(String preferredInterface) {
        Double cpuUsage = readCpuUsage();
        Double memoryUsage = readMemoryUsage();
        String hostname = resolveHostname();
        String osVersion = operatingSystem.toString();

        NetworkInterfaceReading netReading = selectActiveInterface(preferredInterface);
        return new SystemMetricsSnapshot(
                hostname,
                osVersion,
                cpuUsage,
                memoryUsage,
                netReading.connected(),
                netReading.interfaceName(),
                netReading.ipv4Address(),
                netReading.bytesRecv(),
                netReading.bytesSent());
    }

    private Double readCpuUsage() {
        long[] currentTicks = processor.getSystemCpuLoadTicks();
        double load = processor.getSystemCpuLoadBetweenTicks(previousCpuTicks);
        previousCpuTicks = currentTicks;
        if (!Double.isFinite(load) || load < 0.0) {
            return null;
        }
        return round2(Math.max(0.0, Math.min(100.0, load * 100.0)));
    }

    private Double readMemoryUsage() {
        long total = memory.getTotal();
        long available = memory.getAvailable();
        if (total <= 0L) {
            return null;
        }
        double usedPercent = ((double) (total - available) / total) * 100.0;
        return round2(Math.max(0.0, Math.min(100.0, usedPercent)));
    }

    private NetworkInterfaceReading selectActiveInterface(String preferredInterface) {
        List<NetworkIF> interfaces = systemInfo.getHardware().getNetworkIFs();
        NetworkIF best = null;
        for (NetworkIF nif : interfaces) {
            nif.updateAttributes();
            String ipv4 = firstNonLoopbackIpv4(nif.getIPv4addr());
            if (ipv4 == null) {
                continue;
            }
            String name = nif.getName();
            String displayName = nif.getDisplayName();
            if (preferredInterface != null && !preferredInterface.isBlank()) {
                if (preferredInterface.equalsIgnoreCase(name)
                        || (displayName != null && displayName.toLowerCase(Locale.ROOT)
                                .contains(preferredInterface.toLowerCase(Locale.ROOT)))) {
                    best = nif;
                    break;
                }
            }
            if (best == null || scoreInterface(nif) > scoreInterface(best)) {
                best = nif;
            }
        }

        if (best == null) {
            return new NetworkInterfaceReading(false, "none", "0.0.0.0", 0L, 0L);
        }

        String ipv4 = firstNonLoopbackIpv4(best.getIPv4addr());
        boolean connected = ipv4 != null && best.getIfOperStatus() != NetworkIF.IfOperStatus.DOWN;
        String label = (best.getDisplayName() != null && !best.getDisplayName().isBlank())
                ? best.getDisplayName()
                : best.getName();
        return new NetworkInterfaceReading(
                connected,
                label,
                connected ? ipv4 : "0.0.0.0",
                best.getBytesRecv(),
                best.getBytesSent());
    }

    private static int scoreInterface(NetworkIF nif) {
        int score = 0;
        if (nif.getIfOperStatus() == NetworkIF.IfOperStatus.UP) {
            score += 100;
        }
        String combined = (nif.getName() + " " + nif.getDisplayName()).toLowerCase(Locale.ROOT);
        if (combined.contains("wi-fi") || combined.contains("wlan") || combined.contains("wireless")) {
            score += 30;
        } else if (combined.contains("ethernet")) {
            score += 20;
        }
        if (combined.contains("virtual") || combined.contains("vmware")
                || combined.contains("hyper-v") || combined.contains("loopback")) {
            score -= 50;
        }
        if (nif.getBytesRecv() > 0 || nif.getBytesSent() > 0) {
            score += 10;
        }
        return score;
    }

    private static String firstNonLoopbackIpv4(String[] addresses) {
        if (addresses == null) {
            return null;
        }
        return Arrays.stream(addresses)
                .filter(addr -> addr != null && !addr.isBlank() && !addr.startsWith("127.") && !addr.startsWith("169.254."))
                .findFirst()
                .orElse(null);
    }

    private String resolveHostname() {
        try {
            String host = InetAddress.getLocalHost().getHostName();
            if (host != null && !host.isBlank()) {
                return host.trim();
            }
        } catch (UnknownHostException ignored) {
            // Fall back to environment variables
        }
        String computerName = System.getenv("COMPUTERNAME");
        if (computerName != null && !computerName.isBlank()) {
            return computerName.trim();
        }
        return "windows-laptop";
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record NetworkInterfaceReading(
            boolean connected,
            String interfaceName,
            String ipv4Address,
            long bytesRecv,
            long bytesSent) {
    }
}
