package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.model.TelemetryStatistics;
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
import static org.assertj.core.api.Assertions.within;

class TelemetryProcessingServiceTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    private TelemetryService telemetryService;
    private TelemetryProcessingService processingService;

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
        processingService = new TelemetryProcessingService(telemetryService);
    }

    @Test
    void constructorRejectsNullTelemetryService() {
        assertThatThrownBy(() -> new TelemetryProcessingService(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("TelemetryService");
    }

    @Test
    void calculateStatisticsUsesLoadedRecordsFromTelemetryService() {
        telemetryService.loadDefaultTelemetry();

        TelemetryStatistics stats = processingService.calculateStatistics();

        assertThat(stats.getTotalDevices()).isEqualTo(6);
        assertThat(stats.getOnlineDevices()).isEqualTo(3);
        assertThat(stats.getOfflineDevices()).isEqualTo(1);
        assertThat(stats.getDegradedDevices()).isEqualTo(1);
        assertThat(stats.getMaintenanceDevices()).isEqualTo(1);

        assertThat(stats.getAverageCpuUsage()).isCloseTo(38.6667, within(0.001));
        assertThat(stats.getAverageMemoryUsage()).isCloseTo(45.1333, within(0.001));
        assertThat(stats.getTotalNetworkBandwidth()).isCloseTo(2839.1, within(0.001));
        assertThat(stats.getAverageNetworkBandwidth()).isCloseTo(473.1833, within(0.001));
        assertThat(stats.getAveragePacketLoss()).isCloseTo(16.7667, within(0.001));

        assertThat(stats.getHighestCpuDevice()).isNotNull();
        assertThat(stats.getHighestCpuDevice().getDeviceId()).isEqualTo("DEV-002");
        assertThat(stats.getHighestCpuDevice().getCpuUsage()).isEqualTo(78.4);

        assertThat(stats.getHighestBandwidthDevice()).isNotNull();
        assertThat(stats.getHighestBandwidthDevice().getDeviceId()).isEqualTo("DEV-003");
        assertThat(stats.getHighestBandwidthDevice().getNetworkBandwidth()).isEqualTo(920.0);
    }

    @Test
    void calculateStatisticsComputesExactCountsAveragesAndPeakDevices() {
        List<TelemetryRecord> records = List.of(
                record("D-1", "Router-A", 20.0, 40.0, 300.0, 0.5, DeviceStatus.ONLINE),
                record("D-2", "Router-B", 90.0, 80.0, 100.0, 2.5, DeviceStatus.DEGRADED),
                record("D-3", "Switch-C", 40.0, 60.0, 800.0, 0.0, DeviceStatus.ONLINE),
                record("D-4", "Firewall-D", 10.0, 20.0, 200.0, 1.0, DeviceStatus.MAINTENANCE));

        TelemetryStatistics stats = processingService.calculateStatistics(records);

        assertThat(stats.getTotalDevices()).isEqualTo(4);
        assertThat(stats.getOnlineDevices()).isEqualTo(2);
        assertThat(stats.getOfflineDevices()).isEqualTo(0);
        assertThat(stats.getDegradedDevices()).isEqualTo(1);
        assertThat(stats.getMaintenanceDevices()).isEqualTo(1);

        assertThat(stats.getAverageCpuUsage()).isCloseTo(40.0, within(0.0001));
        assertThat(stats.getAverageMemoryUsage()).isCloseTo(50.0, within(0.0001));
        assertThat(stats.getTotalNetworkBandwidth()).isCloseTo(1400.0, within(0.0001));
        assertThat(stats.getAverageNetworkBandwidth()).isCloseTo(350.0, within(0.0001));
        assertThat(stats.getAveragePacketLoss()).isCloseTo(1.0, within(0.0001));

        assertThat(stats.getHighestCpuDevice().getDeviceId()).isEqualTo("D-2");
        assertThat(stats.getHighestBandwidthDevice().getDeviceId()).isEqualTo("D-3");
    }

    @Test
    void calculateStatisticsReturnsEmptySummaryWhenNoRecordsLoadedOrListIsEmpty() {
        TelemetryStatistics fromUnloadedService = processingService.calculateStatistics();
        TelemetryStatistics fromEmptyList = processingService.calculateStatistics(List.of());

        assertThat(fromUnloadedService).isEqualTo(TelemetryStatistics.empty());
        assertThat(fromEmptyList).isEqualTo(TelemetryStatistics.empty());
        assertThat(fromEmptyList.getTotalDevices()).isZero();
        assertThat(fromEmptyList.getOnlineDevices()).isZero();
        assertThat(fromEmptyList.getOfflineDevices()).isZero();
        assertThat(fromEmptyList.getDegradedDevices()).isZero();
        assertThat(fromEmptyList.getMaintenanceDevices()).isZero();
        assertThat(fromEmptyList.getAverageCpuUsage()).isZero();
        assertThat(fromEmptyList.getAverageMemoryUsage()).isZero();
        assertThat(fromEmptyList.getTotalNetworkBandwidth()).isZero();
        assertThat(fromEmptyList.getAverageNetworkBandwidth()).isZero();
        assertThat(fromEmptyList.getAveragePacketLoss()).isZero();
        assertThat(fromEmptyList.getHighestCpuDevice()).isNull();
        assertThat(fromEmptyList.getHighestBandwidthDevice()).isNull();
    }

    @Test
    void calculateStatisticsSafelyHandlesNullListAndNullElements() {
        assertThat(processingService.calculateStatistics(null)).isEqualTo(TelemetryStatistics.empty());
        assertThat(processingService.calculateStatistics(Arrays.asList(null, null)))
                .isEqualTo(TelemetryStatistics.empty());

        TelemetryRecord valid = record("D-10", "Core-1", 50.0, 60.0, 500.0, 0.2, DeviceStatus.ONLINE);
        TelemetryStatistics mixed = processingService.calculateStatistics(Arrays.asList(null, valid, null));

        assertThat(mixed.getTotalDevices()).isEqualTo(1);
        assertThat(mixed.getOnlineDevices()).isEqualTo(1);
        assertThat(mixed.getAverageCpuUsage()).isEqualTo(50.0);
        assertThat(mixed.getHighestCpuDevice()).isEqualTo(valid);
        assertThat(mixed.getHighestBandwidthDevice()).isEqualTo(valid);
    }

    @Test
    void calculateStatisticsSafelyHandlesRecordsWithNullOrNonFiniteFields() {
        TelemetryRecord incompleteRecord = new TelemetryRecord();
        incompleteRecord.setDeviceId("D-INC");
        incompleteRecord.setDeviceName("Incomplete");

        TelemetryRecord validRecord = record("D-VAL", "Valid", 60.0, 40.0, 250.0, 1.0, DeviceStatus.OFFLINE);

        TelemetryStatistics stats = processingService.calculateStatistics(List.of(incompleteRecord, validRecord));

        assertThat(stats.getTotalDevices()).isEqualTo(2);
        assertThat(stats.getOfflineDevices()).isEqualTo(1);
        assertThat(stats.getAverageCpuUsage()).isEqualTo(60.0);
        assertThat(stats.getAverageMemoryUsage()).isEqualTo(40.0);
        assertThat(stats.getTotalNetworkBandwidth()).isEqualTo(250.0);
        assertThat(stats.getAverageNetworkBandwidth()).isEqualTo(250.0);
        assertThat(stats.getAveragePacketLoss()).isEqualTo(1.0);
        assertThat(stats.getHighestCpuDevice()).isEqualTo(validRecord);
        assertThat(stats.getHighestBandwidthDevice()).isEqualTo(validRecord);
    }

    private TelemetryRecord record(
            String id,
            String name,
            double cpu,
            double memory,
            double bandwidth,
            double packetLoss,
            DeviceStatus status) {
        return new TelemetryRecord(
                id,
                name,
                "10.0.0.1",
                Instant.parse("2026-12-05T08:00:00Z"),
                cpu,
                memory,
                bandwidth,
                packetLoss,
                status);
    }
}
