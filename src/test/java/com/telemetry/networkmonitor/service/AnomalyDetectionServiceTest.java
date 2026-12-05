package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.config.AnomalyThresholdsProperties;
import com.telemetry.networkmonitor.config.AnomalyThresholdsProperties.MetricThreshold;
import com.telemetry.networkmonitor.model.AlertSeverity;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.MetricType;
import com.telemetry.networkmonitor.model.TelemetryAlert;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnomalyDetectionServiceTest {

    private static final Instant SAMPLE_TIMESTAMP = Instant.parse("2026-12-05T08:00:00Z");

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    private TelemetryService telemetryService;
    private AnomalyThresholdsProperties thresholds;
    private AnomalyDetectionService anomalyDetectionService;

    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        if (validatorFactory != null) {
            validatorFactory.close();
        }
    }

    @BeforeEach
    void setUp() {
        telemetryService = new TelemetryService(JsonMapper.builder().build(), validator);
        thresholds = new AnomalyThresholdsProperties();
        anomalyDetectionService = new AnomalyDetectionService(telemetryService, thresholds);
    }

    @Test
    void constructorRejectsNullDependencies() {
        assertThatThrownBy(() -> new AnomalyDetectionService(null, thresholds))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("TelemetryService");

        assertThatThrownBy(() -> new AnomalyDetectionService(telemetryService, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("AnomalyThresholdsProperties");
    }

    @Test
    void detectAnomaliesReturnsEmptyListForNormalValues() {
        TelemetryRecord healthy = record("DEV-OK", "Healthy-Router", 74.99, 74.99, 849.99, 0.99);

        List<TelemetryAlert> alerts = anomalyDetectionService.detectAnomalies(List.of(healthy));

        assertThat(alerts).isEmpty();
    }

    @Test
    void detectAnomaliesTriggersWarningAtExactWarningThresholds() {
        TelemetryRecord cpuWarn = record("DEV-1", "CPU-Warn", 75.0, 40.0, 100.0, 0.1);
        TelemetryRecord memWarn = record("DEV-2", "Mem-Warn", 40.0, 75.0, 100.0, 0.1);
        TelemetryRecord lossWarn = record("DEV-3", "Loss-Warn", 40.0, 40.0, 100.0, 1.0);
        TelemetryRecord bwWarn = record("DEV-4", "BW-Warn", 40.0, 40.0, 850.0, 0.1);

        List<TelemetryAlert> alerts = anomalyDetectionService.detectAnomalies(
                List.of(cpuWarn, memWarn, lossWarn, bwWarn));

        assertThat(alerts).containsExactly(
                new TelemetryAlert("DEV-1", "CPU-Warn", MetricType.CPU_USAGE, 75.0, 75.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING),
                new TelemetryAlert("DEV-2", "Mem-Warn", MetricType.MEMORY_USAGE, 75.0, 75.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING),
                new TelemetryAlert("DEV-3", "Loss-Warn", MetricType.PACKET_LOSS, 1.0, 1.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING),
                new TelemetryAlert("DEV-4", "BW-Warn", MetricType.NETWORK_BANDWIDTH, 850.0, 850.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING));
    }

    @Test
    void detectAnomaliesTriggersWarningJustBelowCriticalThreshold() {
        TelemetryRecord justBelowCritical = record("DEV-WARN-MAX", "Warn-Edge", 89.99, 89.99, 949.99, 4.99);

        List<TelemetryAlert> alerts = anomalyDetectionService.detectAnomalies(List.of(justBelowCritical));

        assertThat(alerts).containsExactly(
                new TelemetryAlert("DEV-WARN-MAX", "Warn-Edge", MetricType.CPU_USAGE, 89.99, 75.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING),
                new TelemetryAlert("DEV-WARN-MAX", "Warn-Edge", MetricType.MEMORY_USAGE, 89.99, 75.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING),
                new TelemetryAlert("DEV-WARN-MAX", "Warn-Edge", MetricType.PACKET_LOSS, 4.99, 1.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING),
                new TelemetryAlert("DEV-WARN-MAX", "Warn-Edge", MetricType.NETWORK_BANDWIDTH, 949.99, 850.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING));
    }

    @Test
    void detectAnomaliesSkipsOfflineAndMaintenanceDevicesWhileDetectingDegradedDevices() {
        TelemetryRecord offlineDevice = new TelemetryRecord(
                "DEV-OFF",
                "Offline-Switch",
                "10.0.0.20",
                SAMPLE_TIMESTAMP,
                99.0,
                99.0,
                999.0,
                100.0,
                DeviceStatus.OFFLINE);

        TelemetryRecord maintenanceDevice = new TelemetryRecord(
                "DEV-MAINT",
                "Maintenance-Router",
                "10.0.0.21",
                SAMPLE_TIMESTAMP,
                95.0,
                95.0,
                980.0,
                50.0,
                DeviceStatus.MAINTENANCE);

        TelemetryRecord degradedDevice = new TelemetryRecord(
                "DEV-DEG",
                "Degraded-Firewall",
                "10.0.0.22",
                SAMPLE_TIMESTAMP,
                80.0,
                40.0,
                200.0,
                0.2,
                DeviceStatus.DEGRADED);

        List<TelemetryAlert> alerts = anomalyDetectionService.detectAnomalies(
                List.of(offlineDevice, maintenanceDevice, degradedDevice));

        assertThat(alerts).containsExactly(
                new TelemetryAlert(
                        "DEV-DEG",
                        "Degraded-Firewall",
                        MetricType.CPU_USAGE,
                        80.0,
                        75.0,
                        SAMPLE_TIMESTAMP,
                        AlertSeverity.WARNING));
    }

    @Test
    void detectAnomaliesTriggersCriticalWithoutDuplicateWarning() {
        TelemetryRecord cpuCrit = record("DEV-10", "CPU-Crit", 90.0, 50.0, 200.0, 0.0);
        TelemetryRecord memCrit = record("DEV-11", "Mem-Crit", 50.0, 95.5, 200.0, 0.0);
        TelemetryRecord lossCrit = record("DEV-12", "Loss-Crit", 50.0, 50.0, 200.0, 5.0);
        TelemetryRecord bwCrit = record("DEV-13", "BW-Crit", 50.0, 50.0, 980.0, 0.0);

        List<TelemetryAlert> alerts = anomalyDetectionService.detectAnomalies(
                List.of(cpuCrit, memCrit, lossCrit, bwCrit));

        assertThat(alerts).containsExactly(
                new TelemetryAlert("DEV-10", "CPU-Crit", MetricType.CPU_USAGE, 90.0, 90.0, SAMPLE_TIMESTAMP, AlertSeverity.CRITICAL),
                new TelemetryAlert("DEV-11", "Mem-Crit", MetricType.MEMORY_USAGE, 95.5, 90.0, SAMPLE_TIMESTAMP, AlertSeverity.CRITICAL),
                new TelemetryAlert("DEV-12", "Loss-Crit", MetricType.PACKET_LOSS, 5.0, 5.0, SAMPLE_TIMESTAMP, AlertSeverity.CRITICAL),
                new TelemetryAlert("DEV-13", "BW-Crit", MetricType.NETWORK_BANDWIDTH, 980.0, 950.0, SAMPLE_TIMESTAMP, AlertSeverity.CRITICAL));
    }

    @Test
    void detectAnomaliesGeneratesMultipleAlertsAcrossMetricsAndDevices() {
        TelemetryRecord overloadedDevice = record("DEV-20", "Overloaded-Core", 92.0, 82.0, 960.0, 2.5);
        TelemetryRecord degradedSwitch = record("DEV-21", "Degraded-Switch", 78.0, 50.0, 400.0, 8.0);

        List<TelemetryAlert> alerts = anomalyDetectionService.detectAnomalies(
                List.of(overloadedDevice, degradedSwitch));

        assertThat(alerts).hasSize(6);
        assertThat(alerts)
                .filteredOn(alert -> alert.getDeviceId().equals("DEV-20"))
                .extracting(TelemetryAlert::getMetric, TelemetryAlert::getSeverity)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(MetricType.CPU_USAGE, AlertSeverity.CRITICAL),
                        org.assertj.core.groups.Tuple.tuple(MetricType.MEMORY_USAGE, AlertSeverity.WARNING),
                        org.assertj.core.groups.Tuple.tuple(MetricType.PACKET_LOSS, AlertSeverity.WARNING),
                        org.assertj.core.groups.Tuple.tuple(MetricType.NETWORK_BANDWIDTH, AlertSeverity.CRITICAL));

        assertThat(alerts)
                .filteredOn(alert -> alert.getDeviceId().equals("DEV-21"))
                .extracting(TelemetryAlert::getMetric, TelemetryAlert::getSeverity)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(MetricType.CPU_USAGE, AlertSeverity.WARNING),
                        org.assertj.core.groups.Tuple.tuple(MetricType.PACKET_LOSS, AlertSeverity.CRITICAL));
    }

    @Test
    void detectAnomaliesRespectsCustomConfiguredThresholds() {
        AnomalyThresholdsProperties customThresholds = new AnomalyThresholdsProperties();
        customThresholds.setCpu(new MetricThreshold(50.0, 70.0));
        customThresholds.setBandwidth(new MetricThreshold(300.0, 600.0));
        customThresholds.validateConfiguration();

        AnomalyDetectionService customService = new AnomalyDetectionService(telemetryService, customThresholds);
        TelemetryRecord sample = record("DEV-30", "Custom-Threshold-Device", 65.0, 70.0, 620.0, 0.5);

        List<TelemetryAlert> alerts = customService.detectAnomalies(List.of(sample));

        assertThat(alerts).containsExactly(
                new TelemetryAlert("DEV-30", "Custom-Threshold-Device", MetricType.CPU_USAGE, 65.0, 50.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING),
                new TelemetryAlert("DEV-30", "Custom-Threshold-Device", MetricType.NETWORK_BANDWIDTH, 620.0, 600.0, SAMPLE_TIMESTAMP, AlertSeverity.CRITICAL));
    }

    @Test
    void thresholdPropertiesRejectInvalidThresholdOrder() {
        AnomalyThresholdsProperties invalid = new AnomalyThresholdsProperties();
        invalid.setCpu(new MetricThreshold(95.0, 80.0));

        assertThatThrownBy(invalid::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Warning threshold must not exceed critical threshold");
    }

    @Test
    void detectAnomaliesDetectsAlertsFromLoadedSampleTelemetry() {
        telemetryService.loadDefaultTelemetry();

        List<TelemetryAlert> alerts = anomalyDetectionService.detectAnomalies();

        assertThat(alerts)
                .extracting(TelemetryAlert::getDeviceId, TelemetryAlert::getMetric, TelemetryAlert::getSeverity)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("DEV-002", MetricType.CPU_USAGE, AlertSeverity.WARNING),
                        org.assertj.core.groups.Tuple.tuple("DEV-003", MetricType.NETWORK_BANDWIDTH, AlertSeverity.WARNING));
        assertThatThrownBy(() -> alerts.add(alerts.get(0)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void detectAnomaliesSafelyHandlesNullEmptyNanAndInfinityInputs() {
        assertThat(anomalyDetectionService.detectAnomalies()).isEmpty();
        assertThat(anomalyDetectionService.detectAnomalies(null)).isEmpty();
        assertThat(anomalyDetectionService.detectAnomalies(List.of())).isEmpty();
        assertThat(anomalyDetectionService.detectAnomalies(Arrays.asList(null, null))).isEmpty();

        TelemetryRecord nonFiniteMetrics = new TelemetryRecord(
                "DEV-INF",
                "NonFinite-Metrics",
                "10.0.0.30",
                SAMPLE_TIMESTAMP,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                DeviceStatus.ONLINE);

        TelemetryRecord nullMetrics = new TelemetryRecord(
                "DEV-NULL",
                "Null-Metrics",
                "10.0.0.31",
                SAMPLE_TIMESTAMP,
                null,
                null,
                null,
                null,
                DeviceStatus.ONLINE);

        assertThat(anomalyDetectionService.detectAnomalies(Arrays.asList(null, nonFiniteMetrics, nullMetrics)))
                .isEmpty();
    }

    @Test
    void telemetryAlertRejectsInvalidMetadataAndNumericValues() {
        assertThatThrownBy(() -> new TelemetryAlert(null, "Name", MetricType.CPU_USAGE, 80.0, 75.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new TelemetryAlert(" ", "Name", MetricType.CPU_USAGE, 80.0, 75.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TelemetryAlert("DEV-1", " ", MetricType.CPU_USAGE, 80.0, 75.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TelemetryAlert("DEV-1", "Name", MetricType.CPU_USAGE, 80.0, 75.0, null, AlertSeverity.WARNING))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new TelemetryAlert("DEV-1", "Name", MetricType.CPU_USAGE, Double.NaN, 75.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TelemetryAlert("DEV-1", "Name", MetricType.CPU_USAGE, 80.0, Double.POSITIVE_INFINITY, SAMPLE_TIMESTAMP, AlertSeverity.WARNING))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TelemetryAlert("DEV-1", "Name", MetricType.CPU_USAGE, 80.0, -1.0, SAMPLE_TIMESTAMP, AlertSeverity.WARNING))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private TelemetryRecord record(
            String id,
            String name,
            double cpu,
            double memory,
            double bandwidth,
            double packetLoss) {
        return new TelemetryRecord(
                id,
                name,
                "10.0.0.1",
                SAMPLE_TIMESTAMP,
                cpu,
                memory,
                bandwidth,
                packetLoss,
                DeviceStatus.ONLINE);
    }
}
