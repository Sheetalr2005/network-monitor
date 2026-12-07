package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.controller.TelemetryController;
import com.telemetry.networkmonitor.dto.TelemetryHistoryEntry;
import com.telemetry.networkmonitor.exception.GlobalExceptionHandler;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TelemetryHistoryTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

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

    @Test
    void returnsEmptyHistoryInitiallyAndRejectsOutOfRangeLimits() {
        TelemetryService service = new TelemetryService(JsonMapper.builder().build(), validator, "macos");

        assertThat(service.getRecentHistory(60)).isEmpty();
        assertThatThrownBy(() -> service.getRecentHistory(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 1 and 60");
        assertThatThrownBy(() -> service.getRecentHistory(61))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 1 and 60");
    }

    @Test
    void retainsLatestSixtySamplesInChronologicalOrderWithoutOverwritingPriorSamples() {
        TelemetryService service = new TelemetryService(JsonMapper.builder().build(), validator, "macos");
        Instant baseTime = Instant.parse("2026-12-07T10:00:00Z");

        for (int i = 0; i < 65; i++) {
            TelemetryRecord sample = sampleAt(baseTime.plusSeconds(i * 10L), (double) i, null, null, null);
            service.recordMacBookSample(sample);
        }

        List<TelemetryHistoryEntry> fullHistory = service.getRecentHistory(60);
        assertThat(fullHistory).hasSize(60);
        assertThat(fullHistory.get(0).getTimestamp()).isEqualTo(baseTime.plusSeconds(50L));
        assertThat(fullHistory.get(0).getCpuUsage()).isEqualTo(5.0);
        assertThat(fullHistory.get(59).getTimestamp()).isEqualTo(baseTime.plusSeconds(640L));
        assertThat(fullHistory.get(59).getCpuUsage()).isEqualTo(64.0);

        List<TelemetryHistoryEntry> latestTen = service.getRecentHistory(10);
        assertThat(latestTen).hasSize(10);
        assertThat(latestTen.get(0).getCpuUsage()).isEqualTo(55.0);
        assertThat(latestTen.get(9).getCpuUsage()).isEqualTo(64.0);
    }

    @Test
    void updatesHistoryOnlyInMacosModeAndPreservesHistoryWhenCurrentSnapshotClears() {
        TelemetryService sampleModeService = new TelemetryService(JsonMapper.builder().build(), validator, "sample");
        sampleModeService.loadDefaultTelemetry();
        sampleModeService.recordMacBookSample(sampleAt(Instant.parse("2026-12-07T10:00:00Z"), 25.0, 1.5, 8.0, 0.0));

        assertThat(sampleModeService.getRecentHistory(60)).isEmpty();

        TelemetryService macosService = new TelemetryService(JsonMapper.builder().build(), validator, "macos");
        macosService.recordMacBookSample(sampleAt(Instant.parse("2026-12-07T10:00:00Z"), 30.0, null, null, null));
        macosService.updateLiveRecords(List.of());

        assertThat(macosService.getLoadedRecords()).isEmpty();
        assertThat(macosService.getRecentHistory(60)).hasSize(1);
    }

    @Test
    void historyApiEndpointSerializesNullUnavailableMetricsAndHonorsLimit() throws Exception {
        TelemetryService service = new TelemetryService(JsonMapper.builder().build(), validator, "macos");
        service.recordMacBookSample(sampleAt(Instant.parse("2026-12-07T10:00:00Z"), 31.2, null, null, null));
        service.recordMacBookSample(sampleAt(Instant.parse("2026-12-07T10:00:10Z"), 44.8, 2.5, 14.2, 0.0));

        TelemetryController controller = new TelemetryController(
                service,
                new TelemetryProcessingService(service),
                new AnomalyDetectionService(service, new com.telemetry.networkmonitor.config.AnomalyThresholdsProperties()));

        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(get("/api/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].timestamp").value("2026-12-07T10:00:00Z"))
                .andExpect(jsonPath("$[0].cpuUsage").value(31.2))
                .andExpect(jsonPath("$[0].uploadBandwidthMbps").value(nullValue()))
                .andExpect(jsonPath("$[0].downloadBandwidthMbps").value(nullValue()))
                .andExpect(jsonPath("$[0].packetLoss").value(nullValue()))
                .andExpect(jsonPath("$[0].deviceStatus").value("ONLINE"))
                .andExpect(jsonPath("$[1].timestamp").value("2026-12-07T10:00:10Z"))
                .andExpect(jsonPath("$[1].uploadBandwidthMbps").value(2.5))
                .andExpect(jsonPath("$[1].downloadBandwidthMbps").value(14.2))
                .andExpect(jsonPath("$[1].packetLoss").value(0.0));

        mvc.perform(get("/api/history").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].cpuUsage").value(44.8));
    }

    @Test
    void supportsConcurrentMacBookHistoryUpdatesSafely() throws Exception {
        TelemetryService service = new TelemetryService(JsonMapper.builder().build(), validator, "macos");
        Instant baseTime = Instant.parse("2026-12-07T10:00:00Z");

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch latch = new CountDownLatch(80);
        try {
            for (int i = 0; i < 80; i++) {
                final int idx = i;
                pool.submit(() -> {
                    try {
                        service.recordMacBookSample(sampleAt(baseTime.plusSeconds(idx), 20.0, 1.0, 2.0, 0.0));
                        service.getRecentHistory(20);
                    } finally {
                        latch.countDown();
                    }
                });
            }
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(service.getRecentHistory(60)).hasSize(60);
    }

    private TelemetryRecord sampleAt(
            Instant timestamp,
            Double cpu,
            Double uploadMbps,
            Double downloadMbps,
            Double packetLoss) {
        Double totalMbps = (uploadMbps != null && downloadMbps != null) ? uploadMbps + downloadMbps : null;
        TelemetryRecord record = new TelemetryRecord(
                "MACBOOK-LOCAL",
                "Sheetals-MacBook-Air",
                "192.168.1.42",
                timestamp,
                cpu,
                55.0,
                totalMbps,
                packetLoss,
                DeviceStatus.ONLINE);
        record.setUploadBandwidthMbps(uploadMbps);
        record.setDownloadBandwidthMbps(downloadMbps);
        return record;
    }
}
