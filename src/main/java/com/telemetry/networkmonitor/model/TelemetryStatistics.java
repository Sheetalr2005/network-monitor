package com.telemetry.networkmonitor.model;

import java.util.Objects;

/**
 * Aggregated network monitoring statistics derived from telemetry records.
 */
public class TelemetryStatistics {

    private final int totalDevices;
    private final int onlineDevices;
    private final int offlineDevices;
    private final int degradedDevices;
    private final int maintenanceDevices;
    private final double averageCpuUsage;
    private final double averageMemoryUsage;
    private final double totalNetworkBandwidth;
    private final double averageNetworkBandwidth;
    private final double averagePacketLoss;
    private final TelemetryRecord highestCpuDevice;
    private final TelemetryRecord highestBandwidthDevice;

    public TelemetryStatistics(
            int totalDevices,
            int onlineDevices,
            int offlineDevices,
            int degradedDevices,
            int maintenanceDevices,
            double averageCpuUsage,
            double averageMemoryUsage,
            double totalNetworkBandwidth,
            double averageNetworkBandwidth,
            double averagePacketLoss,
            TelemetryRecord highestCpuDevice,
            TelemetryRecord highestBandwidthDevice) {
        this.totalDevices = totalDevices;
        this.onlineDevices = onlineDevices;
        this.offlineDevices = offlineDevices;
        this.degradedDevices = degradedDevices;
        this.maintenanceDevices = maintenanceDevices;
        this.averageCpuUsage = averageCpuUsage;
        this.averageMemoryUsage = averageMemoryUsage;
        this.totalNetworkBandwidth = totalNetworkBandwidth;
        this.averageNetworkBandwidth = averageNetworkBandwidth;
        this.averagePacketLoss = averagePacketLoss;
        this.highestCpuDevice = highestCpuDevice;
        this.highestBandwidthDevice = highestBandwidthDevice;
    }

    /**
     * Returns an empty statistics summary used when no telemetry records are available.
     */
    public static TelemetryStatistics empty() {
        return new TelemetryStatistics(
                0,
                0,
                0,
                0,
                0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                null,
                null);
    }

    public int getTotalDevices() {
        return totalDevices;
    }

    public int getOnlineDevices() {
        return onlineDevices;
    }

    public int getOfflineDevices() {
        return offlineDevices;
    }

    public int getDegradedDevices() {
        return degradedDevices;
    }

    public int getMaintenanceDevices() {
        return maintenanceDevices;
    }

    public double getAverageCpuUsage() {
        return averageCpuUsage;
    }

    public double getAverageMemoryUsage() {
        return averageMemoryUsage;
    }

    public double getTotalNetworkBandwidth() {
        return totalNetworkBandwidth;
    }

    public double getAverageNetworkBandwidth() {
        return averageNetworkBandwidth;
    }

    public double getAveragePacketLoss() {
        return averagePacketLoss;
    }

    public TelemetryRecord getHighestCpuDevice() {
        return highestCpuDevice;
    }

    public TelemetryRecord getHighestBandwidthDevice() {
        return highestBandwidthDevice;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TelemetryStatistics that)) {
            return false;
        }
        return totalDevices == that.totalDevices
                && onlineDevices == that.onlineDevices
                && offlineDevices == that.offlineDevices
                && degradedDevices == that.degradedDevices
                && maintenanceDevices == that.maintenanceDevices
                && Double.compare(averageCpuUsage, that.averageCpuUsage) == 0
                && Double.compare(averageMemoryUsage, that.averageMemoryUsage) == 0
                && Double.compare(totalNetworkBandwidth, that.totalNetworkBandwidth) == 0
                && Double.compare(averageNetworkBandwidth, that.averageNetworkBandwidth) == 0
                && Double.compare(averagePacketLoss, that.averagePacketLoss) == 0
                && Objects.equals(highestCpuDevice, that.highestCpuDevice)
                && Objects.equals(highestBandwidthDevice, that.highestBandwidthDevice);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                totalDevices,
                onlineDevices,
                offlineDevices,
                degradedDevices,
                maintenanceDevices,
                averageCpuUsage,
                averageMemoryUsage,
                totalNetworkBandwidth,
                averageNetworkBandwidth,
                averagePacketLoss,
                highestCpuDevice,
                highestBandwidthDevice);
    }

    @Override
    public String toString() {
        return "TelemetryStatistics{"
                + "totalDevices=" + totalDevices
                + ", onlineDevices=" + onlineDevices
                + ", offlineDevices=" + offlineDevices
                + ", degradedDevices=" + degradedDevices
                + ", maintenanceDevices=" + maintenanceDevices
                + ", averageCpuUsage=" + averageCpuUsage
                + ", averageMemoryUsage=" + averageMemoryUsage
                + ", totalNetworkBandwidth=" + totalNetworkBandwidth
                + ", averageNetworkBandwidth=" + averageNetworkBandwidth
                + ", averagePacketLoss=" + averagePacketLoss
                + ", highestCpuDevice=" + highestCpuDevice
                + ", highestBandwidthDevice=" + highestBandwidthDevice
                + '}';
    }
}
