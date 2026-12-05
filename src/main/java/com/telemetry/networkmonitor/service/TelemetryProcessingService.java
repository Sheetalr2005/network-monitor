package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.model.TelemetryStatistics;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.DoubleStream;

/**
 * Service responsible for processing telemetry records and computing summary statistics.
 */
@Service
public class TelemetryProcessingService {

    private final TelemetryService telemetryService;

    public TelemetryProcessingService(TelemetryService telemetryService) {
        this.telemetryService = Objects.requireNonNull(telemetryService, "TelemetryService must not be null");
    }

    /**
     * Calculates summary statistics from the telemetry records currently held in {@link TelemetryService}.
     */
    public TelemetryStatistics calculateStatistics() {
        return calculateStatistics(telemetryService.getLoadedRecords());
    }

    /**
     * Calculates summary statistics from the provided list of telemetry records.
     *
     * @param records telemetry records to aggregate (may be {@code null} or empty)
     * @return computed statistics, or {@link TelemetryStatistics#empty()} if no valid records exist
     */
    public TelemetryStatistics calculateStatistics(List<TelemetryRecord> records) {
        if (records == null || records.isEmpty()) {
            return TelemetryStatistics.empty();
        }

        List<TelemetryRecord> validRecords = records.stream()
                .filter(Objects::nonNull)
                .toList();

        if (validRecords.isEmpty()) {
            return TelemetryStatistics.empty();
        }

        int totalDevices = validRecords.size();
        int onlineDevices = countByStatus(validRecords, DeviceStatus.ONLINE);
        int offlineDevices = countByStatus(validRecords, DeviceStatus.OFFLINE);
        int degradedDevices = countByStatus(validRecords, DeviceStatus.DEGRADED);
        int maintenanceDevices = countByStatus(validRecords, DeviceStatus.MAINTENANCE);

        double averageCpuUsage = calculateAverage(validRecords, TelemetryRecord::getCpuUsage);
        double averageMemoryUsage = calculateAverage(validRecords, TelemetryRecord::getMemoryUsage);
        double totalNetworkBandwidth = calculateSum(validRecords, TelemetryRecord::getNetworkBandwidth);
        double averageNetworkBandwidth = calculateAverage(validRecords, TelemetryRecord::getNetworkBandwidth);
        double averagePacketLoss = calculateAverage(validRecords, TelemetryRecord::getPacketLoss);

        TelemetryRecord highestCpuDevice = findHighestByMetric(validRecords, TelemetryRecord::getCpuUsage);
        TelemetryRecord highestBandwidthDevice = findHighestByMetric(validRecords, TelemetryRecord::getNetworkBandwidth);

        return new TelemetryStatistics(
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

    private int countByStatus(List<TelemetryRecord> records, DeviceStatus status) {
        return (int) records.stream()
                .filter(record -> record.getDeviceStatus() == status)
                .count();
    }

    private double calculateSum(List<TelemetryRecord> records, Function<TelemetryRecord, Double> metricExtractor) {
        return finiteMetricStream(records, metricExtractor).sum();
    }

    private double calculateAverage(List<TelemetryRecord> records, Function<TelemetryRecord, Double> metricExtractor) {
        return finiteMetricStream(records, metricExtractor)
                .average()
                .orElse(0.0);
    }

    private DoubleStream finiteMetricStream(
            List<TelemetryRecord> records,
            Function<TelemetryRecord, Double> metricExtractor) {
        return records.stream()
                .map(metricExtractor)
                .filter(value -> value != null && Double.isFinite(value))
                .mapToDouble(Double::doubleValue);
    }

    private TelemetryRecord findHighestByMetric(
            List<TelemetryRecord> records,
            Function<TelemetryRecord, Double> metricExtractor) {
        return records.stream()
                .filter(record -> {
                    Double value = metricExtractor.apply(record);
                    return value != null && Double.isFinite(value);
                })
                .max(Comparator.comparingDouble(record -> metricExtractor.apply(record)))
                .orElse(null);
    }
}
