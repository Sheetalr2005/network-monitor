package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.exception.TelemetryIngestionException;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TelemetryServiceTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    private TelemetryService telemetryService;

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
    }

    @Test
    void constructorRejectsNullDependencies() {
        JsonMapper mapper = JsonMapper.builder().build();

        assertThatThrownBy(() -> new TelemetryService(null, validator))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("ObjectMapper");

        assertThatThrownBy(() -> new TelemetryService(mapper, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("Validator");
    }

    @Test
    void loadDefaultTelemetryLoadsSixValidDevicesAndReturnsImmutableSnapshot() {
        List<TelemetryRecord> records = telemetryService.loadDefaultTelemetry();

        assertThat(records).hasSize(6);
        assertThat(telemetryService.getLoadedRecords()).containsExactlyElementsOf(records);
        assertThatThrownBy(() -> telemetryService.getLoadedRecords().add(records.get(0)))
                .isInstanceOf(UnsupportedOperationException.class);

        TelemetryRecord first = records.get(0);
        assertThat(first.getDeviceId()).isEqualTo("DEV-001");
        assertThat(first.getDeviceName()).isEqualTo("Core-Router-01");
        assertThat(first.getIpAddress()).isEqualTo("10.0.0.1");
        assertThat(first.getTimestamp()).isEqualTo(Instant.parse("2026-12-05T07:30:00Z"));
        assertThat(first.getCpuUsage()).isEqualTo(42.5);
        assertThat(first.getMemoryUsage()).isEqualTo(58.2);
        assertThat(first.getNetworkBandwidth()).isEqualTo(845.6);
        assertThat(first.getPacketLoss()).isEqualTo(0.02);
        assertThat(first.getDeviceStatus()).isEqualTo(DeviceStatus.ONLINE);
    }

    @Test
    void parseAndValidateJsonParsesValidTelemetryArray() {
        String validJson = """
                [
                  {
                    "deviceId": "DEV-101",
                    "deviceName": "Branch-Router-01",
                    "ipAddress": "192.168.1.1",
                    "timestamp": "2026-12-05T08:00:00Z",
                    "cpuUsage": 55.0,
                    "memoryUsage": 62.5,
                    "networkBandwidth": 320.0,
                    "packetLoss": 0.5,
                    "deviceStatus": "DEGRADED"
                  }
                ]
                """;

        List<TelemetryRecord> records = telemetryService.parseAndValidateJson(validJson);

        assertThat(records).hasSize(1);
        TelemetryRecord record = records.get(0);
        assertThat(record.getDeviceId()).isEqualTo("DEV-101");
        assertThat(record.getDeviceStatus()).isEqualTo(DeviceStatus.DEGRADED);
        assertThat(record.getTimestamp()).isEqualTo(Instant.parse("2026-12-05T08:00:00Z"));
    }

    @Test
    void parseAndValidateJsonAcceptsValidBoundaryValuesZeroAndHundred() {
        String boundaryJson = """
                [
                  {
                    "deviceId": "DEV-MIN",
                    "deviceName": "Boundary-Min",
                    "ipAddress": "0.0.0.0",
                    "timestamp": "2026-12-05T08:00:00Z",
                    "cpuUsage": 0.0,
                    "memoryUsage": 0.0,
                    "networkBandwidth": 0.0,
                    "packetLoss": 0.0,
                    "deviceStatus": "OFFLINE"
                  },
                  {
                    "deviceId": "DEV-MAX",
                    "deviceName": "Boundary-Max",
                    "ipAddress": "255.255.255.255",
                    "timestamp": "2026-12-05T08:05:00Z",
                    "cpuUsage": 100.0,
                    "memoryUsage": 100.0,
                    "networkBandwidth": 10000.0,
                    "packetLoss": 100.0,
                    "deviceStatus": "ONLINE"
                  }
                ]
                """;

        List<TelemetryRecord> records = telemetryService.parseAndValidateJson(boundaryJson);

        assertThat(records).hasSize(2);
        assertThat(records.get(0).getCpuUsage()).isEqualTo(0.0);
        assertThat(records.get(0).getNetworkBandwidth()).isEqualTo(0.0);
        assertThat(records.get(1).getCpuUsage()).isEqualTo(100.0);
        assertThat(records.get(1).getPacketLoss()).isEqualTo(100.0);
    }

    @Test
    void parseAndValidateJsonThrowsOnMalformedAndNonArrayJson() {
        String malformedJson = "{ \"deviceId\": \"DEV-001\" ";
        String nonArrayJson = """
                {
                  "deviceId": "DEV-001",
                  "deviceName": "Single-Object"
                }
                """;

        assertThatThrownBy(() -> telemetryService.parseAndValidateJson(malformedJson))
                .isInstanceOf(TelemetryIngestionException.class)
                .hasMessageContaining("Invalid telemetry JSON format");

        assertThatThrownBy(() -> telemetryService.parseAndValidateJson(nonArrayJson))
                .isInstanceOf(TelemetryIngestionException.class)
                .hasMessageContaining("Invalid telemetry JSON format");
    }

    @Test
    void parseAndValidateJsonThrowsOnBlankEmptyArrayAndNullElement() {
        assertThatThrownBy(() -> telemetryService.parseAndValidateJson("   "))
                .isInstanceOf(TelemetryIngestionException.class)
                .hasMessageContaining("must not be blank");

        assertThatThrownBy(() -> telemetryService.parseAndValidateJson("[]"))
                .isInstanceOf(TelemetryIngestionException.class)
                .hasMessageContaining("at least one record");

        assertThatThrownBy(() -> telemetryService.parseAndValidateJson("[null]"))
                .isInstanceOf(TelemetryIngestionException.class)
                .satisfies(ex -> {
                    TelemetryIngestionException ingestionEx = (TelemetryIngestionException) ex;
                    assertThat(ingestionEx.getValidationErrors())
                            .containsExactly("Record[0]: must not be null");
                });
    }

    @Test
    void parseAndValidateJsonThrowsOnInvalidEnumStatus() {
        String invalidStatusJson = """
                [
                  {
                    "deviceId": "DEV-102",
                    "deviceName": "Test-Switch",
                    "ipAddress": "10.1.1.1",
                    "timestamp": "2026-12-05T08:00:00Z",
                    "cpuUsage": 20.0,
                    "memoryUsage": 30.0,
                    "networkBandwidth": 100.0,
                    "packetLoss": 0.0,
                    "deviceStatus": "UNKNOWN_STATE"
                  }
                ]
                """;

        assertThatThrownBy(() -> telemetryService.parseAndValidateJson(invalidStatusJson))
                .isInstanceOf(TelemetryIngestionException.class)
                .hasMessageContaining("Invalid telemetry JSON format");
    }

    @Test
    void parseAndValidateJsonThrowsWhenValidationConstraintsFailIncludingBlankDeviceName() {
        String invalidDataJson = """
                [
                  {
                    "deviceId": "",
                    "deviceName": "   ",
                    "ipAddress": "999.999.1.1",
                    "timestamp": null,
                    "cpuUsage": 100.01,
                    "memoryUsage": -0.01,
                    "networkBandwidth": -0.01,
                    "packetLoss": 100.01,
                    "deviceStatus": null
                  }
                ]
                """;

        assertThatThrownBy(() -> telemetryService.parseAndValidateJson(invalidDataJson))
                .isInstanceOf(TelemetryIngestionException.class)
                .satisfies(ex -> {
                    TelemetryIngestionException ingestionEx = (TelemetryIngestionException) ex;
                    assertThat(ingestionEx.getValidationErrors())
                            .containsExactlyInAnyOrder(
                                    "Record[0].cpuUsage: CPU usage must not exceed 100.0%",
                                    "Record[0].deviceId: Device ID must not be blank",
                                    "Record[0].deviceName: Device name must not be blank",
                                    "Record[0].deviceStatus: Device status must not be null",
                                    "Record[0].ipAddress: IP address must be a valid IPv4 address",
                                    "Record[0].memoryUsage: Memory usage must be at least 0.0%",
                                    "Record[0].networkBandwidth: Network bandwidth must be non-negative",
                                    "Record[0].packetLoss: Packet loss must not exceed 100.0%",
                                    "Record[0].timestamp: Timestamp must not be null");
                });
    }

    @Test
    void parseAndValidateJsonRejectsInvalidLowerAndUpperBoundaries() {
        String belowZeroJson = """
                [
                  {
                    "deviceId": "DEV-201",
                    "deviceName": "Low-Boundary-Test",
                    "ipAddress": "10.0.0.5",
                    "timestamp": "2026-12-05T08:00:00Z",
                    "cpuUsage": -0.01,
                    "memoryUsage": 50.0,
                    "networkBandwidth": 100.0,
                    "packetLoss": -0.01,
                    "deviceStatus": "ONLINE"
                  }
                ]
                """;

        assertThatThrownBy(() -> telemetryService.parseAndValidateJson(belowZeroJson))
                .isInstanceOf(TelemetryIngestionException.class)
                .satisfies(ex -> {
                    TelemetryIngestionException ingestionEx = (TelemetryIngestionException) ex;
                    assertThat(ingestionEx.getValidationErrors())
                            .containsExactlyInAnyOrder(
                                    "Record[0].cpuUsage: CPU usage must be at least 0.0%",
                                    "Record[0].packetLoss: Packet loss must be at least 0.0%");
                });

        String aboveHundredJson = """
                [
                  {
                    "deviceId": "DEV-202",
                    "deviceName": "High-Boundary-Test",
                    "ipAddress": "10.0.0.6",
                    "timestamp": "2026-12-05T08:00:00Z",
                    "cpuUsage": 50.0,
                    "memoryUsage": 100.01,
                    "networkBandwidth": 100.0,
                    "packetLoss": 50.0,
                    "deviceStatus": "ONLINE"
                  }
                ]
                """;

        assertThatThrownBy(() -> telemetryService.parseAndValidateJson(aboveHundredJson))
                .isInstanceOf(TelemetryIngestionException.class)
                .satisfies(ex -> {
                    TelemetryIngestionException ingestionEx = (TelemetryIngestionException) ex;
                    assertThat(ingestionEx.getValidationErrors())
                            .containsExactly("Record[0].memoryUsage: Memory usage must not exceed 100.0%");
                });
    }

    @Test
    void validationRejectsNonFiniteBandwidthValues() {
        TelemetryRecord infiniteBandwidth = new TelemetryRecord(
                "DEV-301",
                "Infinity-Test",
                "10.0.0.7",
                Instant.parse("2026-12-05T08:00:00Z"),
                10.0,
                20.0,
                Double.POSITIVE_INFINITY,
                0.0,
                DeviceStatus.ONLINE);

        Set<ConstraintViolation<TelemetryRecord>> infinityViolations = validator.validate(infiniteBandwidth);
        assertThat(infinityViolations)
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactly("networkBandwidth");

        TelemetryRecord nanBandwidth = new TelemetryRecord(
                "DEV-302",
                "NaN-Test",
                "10.0.0.8",
                Instant.parse("2026-12-05T08:00:00Z"),
                10.0,
                20.0,
                Double.NaN,
                0.0,
                DeviceStatus.ONLINE);

        Set<ConstraintViolation<TelemetryRecord>> nanViolations = validator.validate(nanBandwidth);
        assertThat(nanViolations)
                .extracting(v -> v.getPropertyPath().toString())
                .contains("networkBandwidth");

        TelemetryRecord negInfinityBandwidth = new TelemetryRecord(
                "DEV-303",
                "Neg-Infinity-Test",
                "10.0.0.9",
                Instant.parse("2026-12-05T08:00:00Z"),
                10.0,
                20.0,
                Double.NEGATIVE_INFINITY,
                0.0,
                DeviceStatus.ONLINE);

        Set<ConstraintViolation<TelemetryRecord>> negInfinityViolations = validator.validate(negInfinityBandwidth);
        assertThat(negInfinityViolations)
                .extracting(v -> v.getPropertyPath().toString())
                .contains("networkBandwidth");
    }

    @Test
    void loadFromClasspathThrowsOnBlankNullOrMissingResource() {
        assertThatThrownBy(() -> telemetryService.loadFromClasspath(null))
                .isInstanceOf(TelemetryIngestionException.class)
                .hasMessageContaining("must not be blank");

        assertThatThrownBy(() -> telemetryService.loadFromClasspath("   "))
                .isInstanceOf(TelemetryIngestionException.class)
                .hasMessageContaining("must not be blank");

        assertThatThrownBy(() -> telemetryService.loadFromClasspath("data/does-not-exist.json"))
                .isInstanceOf(TelemetryIngestionException.class)
                .hasMessageContaining("Telemetry resource not found");
    }
}
