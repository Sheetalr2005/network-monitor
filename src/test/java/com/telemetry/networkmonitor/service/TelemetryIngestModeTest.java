package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.dto.TelemetryHistoryEntry;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class TelemetryIngestModeTest {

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
    void ingestModeInitializesWithoutSampleDataAndRecordsRollingHistoryWithNullOptionalMetrics() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-07T12:00:00Z"));
        TelemetryService service = new TelemetryService(
                JsonMapper.builder().build(), validator, "ingest", clock);

        service.init();
        assertThat(service.getSourceMode()).isEqualTo("ingest");
        assertThat(service.getLoadedRecords()).isEmpty();
        assertThat(service.getRecentHistory(60)).isEmpty();

        for (int i = 0; i < 62; i++) {
            Instant sampleTime = Instant.parse("2026-12-07T12:00:00Z").plusSeconds(i * 10L);
            clock.set(sampleTime);
            Double upload = i == 0 ? null : 1.25 + i;
            Double download = i == 0 ? null : 5.5 + i;
            Double loss = i == 0 ? null : 0.0;
            service.recordMacBookSample(sampleAt(sampleTime, 20.0 + i, upload, download, loss));
        }

        assertThat(service.getLoadedRecords()).hasSize(1);
        assertThat(service.getLoadedRecords().get(0).getCpuUsage()).isEqualTo(81.0);

        List<TelemetryHistoryEntry> history = service.getRecentHistory(60);
        assertThat(history).hasSize(60);
        assertThat(history.get(0).getCpuUsage()).isEqualTo(22.0);
        assertThat(history.get(59).getCpuUsage()).isEqualTo(81.0);

        // Verify initial sample preserves null optional metrics when within window
        TelemetryService nullableService = new TelemetryService(
                JsonMapper.builder().build(), validator, "ingest", clock);
        nullableService.recordMacBookSample(sampleAt(clock.instant(), 18.5, null, null, null));
        List<TelemetryHistoryEntry> single = nullableService.getRecentHistory(60);
        assertThat(single).hasSize(1);
        assertThat(single.get(0).getUploadBandwidthMbps()).isNull();
        assertThat(single.get(0).getDownloadBandwidthMbps()).isNull();
        assertThat(single.get(0).getPacketLoss()).isNull();
    }

    @Test
    void expiresStaleSnapshotAfterFortyFiveSecondsWhilePreservingHistoryAndRecoversOnFreshSample() {
        Instant t0 = Instant.parse("2026-12-07T12:00:00Z");
        MutableClock clock = new MutableClock(t0);
        TelemetryService service = new TelemetryService(
                JsonMapper.builder().build(), validator, "ingest", clock);
        service.init();

        TelemetryRecord first = sampleAt(t0, 24.0, null, null, 0.0);
        service.recordMacBookSample(first);
        assertThat(service.getLastIngestReceivedAt()).isEqualTo(t0);
        assertThat(service.getLoadedRecords()).containsExactly(first);

        // 44 seconds elapsed -> still fresh
        clock.set(t0.plusSeconds(44));
        assertThat(service.getLoadedRecords()).containsExactly(first);
        assertThat(service.clearStaleIngestSnapshotIfExpired()).isFalse();

        // 45 seconds elapsed -> active snapshot clears, historical samples remain intact
        clock.set(t0.plusSeconds(45));
        assertThat(service.getLoadedRecords()).isEmpty();
        assertThat(service.getLastIngestReceivedAt()).isNull();
        assertThat(service.getRecentHistory(60)).hasSize(1);
        assertThat(service.getRecentHistory(60).get(0).getTimestamp()).isEqualTo(t0);

        // Fresh sample arrives at +50s -> active snapshot recovers and history appends chronologically
        Instant tRecovery = t0.plusSeconds(50);
        clock.set(tRecovery);
        TelemetryRecord recovered = sampleAt(tRecovery, 37.5, 2.0, 12.0, 0.0);
        service.recordMacBookSample(recovered);

        assertThat(service.getLoadedRecords()).containsExactly(recovered);
        assertThat(service.getLastIngestReceivedAt()).isEqualTo(tRecovery);
        List<TelemetryHistoryEntry> history = service.getRecentHistory(60);
        assertThat(history).hasSize(2);
        assertThat(history.get(0).getTimestamp()).isEqualTo(t0);
        assertThat(history.get(1).getTimestamp()).isEqualTo(tRecovery);
        assertThat(history.get(1).getCpuUsage()).isEqualTo(37.5);
    }

    @Test
    void macosModeIsUnaffectedByIngestStaleExpiration() {
        Instant t0 = Instant.parse("2026-12-07T12:00:00Z");
        MutableClock clock = new MutableClock(t0);
        TelemetryService macosService = new TelemetryService(
                JsonMapper.builder().build(), validator, "macos", clock);

        TelemetryRecord sample = sampleAt(t0, 30.0, 1.0, 4.0, 0.0);
        macosService.recordMacBookSample(sample);

        clock.set(t0.plusSeconds(120));
        assertThat(macosService.clearStaleIngestSnapshotIfExpired()).isFalse();
        // Unlike ingest mode (which clears getLoadedRecords() to empty), macos multi-device mode
        // keeps the registered device card visible and marks it STALE / OFFLINE after timeout.
        assertThat(macosService.getLoadedRecords()).hasSize(1);
        assertThat(macosService.getLoadedRecords().get(0).getDeviceId()).isEqualTo(sample.getDeviceId());
        assertThat(macosService.getLoadedRecords().get(0).getStale()).isTrue();
        assertThat(macosService.getRecentHistory(60)).hasSize(1);
    }

    @Test
    void concurrentIngestAndStaleChecksNeverClearFreshSnapshotOrCorruptHistory() throws Exception {
        Instant t0 = Instant.parse("2026-12-07T12:00:00Z");
        MutableClock clock = new MutableClock(t0);
        TelemetryService service = new TelemetryService(
                JsonMapper.builder().build(), validator, "ingest", clock);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch latch = new CountDownLatch(120);
        try {
            for (int i = 0; i < 120; i++) {
                final int idx = i;
                pool.submit(() -> {
                    try {
                        if (idx % 3 == 0) {
                            Instant sampleTime = t0.plusSeconds(idx);
                            clock.set(sampleTime);
                            service.recordMacBookSample(sampleAt(sampleTime, 25.0, 1.0, 3.0, 0.0));
                        } else {
                            service.clearStaleIngestSnapshotIfExpired();
                            service.getLoadedRecords();
                            service.getRecentHistory(60);
                        }
                    } finally {
                        latch.countDown();
                    }
                });
            }
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        // Record a fresh sample at current clock and verify stale check does not clear it
        Instant finalTime = t0.plusSeconds(200);
        clock.set(finalTime);
        TelemetryRecord fresh = sampleAt(finalTime, 41.0, 2.5, 9.0, 0.0);
        service.recordMacBookSample(fresh);

        assertThat(service.clearStaleIngestSnapshotIfExpired()).isFalse();
        assertThat(service.getLoadedRecords()).containsExactly(fresh);
        assertThat(service.getRecentHistory(60)).hasSizeLessThanOrEqualTo(60);
        assertThat(service.getRecentHistory(60)).isNotEmpty();
    }

    private TelemetryRecord sampleAt(
            Instant timestamp,
            Double cpu,
            Double uploadMbps,
            Double downloadMbps,
            Double packetLoss) {
        Double totalMbps = (uploadMbps != null && downloadMbps != null) ? uploadMbps + downloadMbps : null;
        TelemetryRecord record = new TelemetryRecord(
                "SHEETALS-MACBOOK-AIR",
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

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        private MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void set(Instant next) {
            current.set(next);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
