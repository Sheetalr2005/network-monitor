package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.config.AnomalyThresholdsProperties;
import com.telemetry.networkmonitor.config.AnomalyThresholdsProperties.MetricThreshold;
import com.telemetry.networkmonitor.model.AlertSeverity;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.MetricType;
import com.telemetry.networkmonitor.model.TelemetryAlert;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Service responsible for evaluating telemetry records against configurable thresholds
 * and generating {@link TelemetryAlert} instances when anomalies are detected.
 */
@Service
public class AnomalyDetectionService {

    private final TelemetryService telemetryService;
    private final AnomalyThresholdsProperties thresholds;
    private final List<MetricRule> metricRules;

    public AnomalyDetectionService(
            TelemetryService telemetryService,
            AnomalyThresholdsProperties thresholds) {
        this.telemetryService = Objects.requireNonNull(telemetryService, "TelemetryService must not be null");
        this.thresholds = Objects.requireNonNull(thresholds, "AnomalyThresholdsProperties must not be null");
        this.metricRules = List.of(
                new MetricRule(MetricType.CPU_USAGE, TelemetryRecord::getCpuUsage, this.thresholds::getCpu),
                new MetricRule(MetricType.MEMORY_USAGE, TelemetryRecord::getMemoryUsage, this.thresholds::getMemory),
                new MetricRule(MetricType.PACKET_LOSS, TelemetryRecord::getPacketLoss, this.thresholds::getPacketLoss),
                new MetricRule(
                        MetricType.NETWORK_BANDWIDTH,
                        TelemetryRecord::getNetworkBandwidth,
                        this.thresholds::getBandwidth));
    }

    /**
     * Evaluates the telemetry records currently held in {@link TelemetryService}.
     */
    public List<TelemetryAlert> detectAnomalies() {
        return detectAnomalies(telemetryService.getLoadedRecords());
    }

    /**
     * Evaluates the provided telemetry records and returns all generated alerts.
     *
     * @param records telemetry records to inspect (may be {@code null} or empty)
     * @return immutable list of generated alerts
     */
    public List<TelemetryAlert> detectAnomalies(List<TelemetryRecord> records) {
        if (records == null || records.isEmpty()) {
            return List.of();
        }

        List<TelemetryAlert> alerts = new ArrayList<>();
        for (TelemetryRecord record : records) {
            if (!isEligibleForMetricAlerts(record)) {
                continue;
            }
            evaluateRecord(record, alerts);
        }
        return List.copyOf(alerts);
    }

    private boolean isEligibleForMetricAlerts(TelemetryRecord record) {
        if (record == null) {
            return false;
        }
        DeviceStatus status = record.getDeviceStatus();
        return status == DeviceStatus.ONLINE || status == DeviceStatus.DEGRADED;
    }

    private void evaluateRecord(TelemetryRecord record, List<TelemetryAlert> alerts) {
        for (MetricRule rule : metricRules) {
            Double actualValue = rule.extractor().apply(record);
            if (actualValue == null || !Double.isFinite(actualValue)) {
                continue;
            }

            MetricThreshold threshold = rule.thresholdSupplier().get();
            if (threshold == null) {
                continue;
            }

            if (actualValue >= threshold.getCritical()) {
                alerts.add(createAlert(record, rule.metric(), actualValue, threshold.getCritical(), AlertSeverity.CRITICAL));
            } else if (actualValue >= threshold.getWarning()) {
                alerts.add(createAlert(record, rule.metric(), actualValue, threshold.getWarning(), AlertSeverity.WARNING));
            }
        }
    }

    private TelemetryAlert createAlert(
            TelemetryRecord record,
            MetricType metric,
            double actualValue,
            double thresholdValue,
            AlertSeverity severity) {
        return new TelemetryAlert(
                record.getDeviceId(),
                record.getDeviceName(),
                record.getPlatform(),
                metric,
                actualValue,
                thresholdValue,
                record.getTimestamp(),
                severity);
    }

    private record MetricRule(
            MetricType metric,
            Function<TelemetryRecord, Double> extractor,
            Supplier<MetricThreshold> thresholdSupplier) {
    }
}
