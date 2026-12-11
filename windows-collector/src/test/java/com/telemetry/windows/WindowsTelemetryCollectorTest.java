package com.telemetry.windows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.telemetry.windows.SystemMetricsProvider.SystemMetricsSnapshot;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WindowsTelemetryCollectorTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-09T11:00:00Z");

    @Test
    void collectsWindowsMetricsComputesThroughputDeltasAndHandlesCounterReset() throws Exception {
        CollectorConfig config = new CollectorConfig(
                "http://192.168.1.25:8081/",
                "demo-token",
                "win_laptop_01",
                "Student-Windows-Laptop",
                null,
                10_000L,
                true,
                "1.1.1.1",
                3,
                1000);

        AtomicLong nanoClock = new AtomicLong(10_000_000_000L);
        AtomicReference<SystemMetricsSnapshot> snapshotRef = new AtomicReference<>(
                new SystemMetricsSnapshot(
                        "DESKTOP-123",
                        "Microsoft Windows 11 Pro 24H2",
                        42.5,
                        63.4,
                        true,
                        "Wi-Fi",
                        "192.168.1.45",
                        100_000_000L,
                        25_000_000L));

        WindowsPingProbe stubPing = new WindowsPingProbe() {
            @Override
            public Double measurePacketLoss(String target, int count, int timeoutMs) {
                return 0.0;
            }
        };

        WindowsTelemetryCollector collector = new WindowsTelemetryCollector(
                config,
                ignored -> snapshotRef.get(),
                stubPing,
                nanoClock::get,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        Map<String, Object> first = collector.collectTelemetryPayload();
        assertThat(first.get("deviceId")).isEqualTo("WIN_LAPTOP_01");
        assertThat(first.get("deviceName")).isEqualTo("Student-Windows-Laptop");
        assertThat(first.get("platform")).isEqualTo("WINDOWS");
        assertThat(first.get("osVersion")).isEqualTo("Microsoft Windows 11 Pro 24H2");
        assertThat(first.get("cpuUsage")).isEqualTo(42.5);
        assertThat(first.get("memoryUsage")).isEqualTo(63.4);
        assertThat(first.get("downloadBandwidthMbps")).isNull();
        assertThat(first.get("uploadBandwidthMbps")).isNull();
        assertThat(first.get("networkBandwidth")).isNull();
        assertThat(first.get("packetLoss")).isEqualTo(0.0);
        assertThat(first.get("deviceStatus")).isEqualTo("ONLINE");

        // Advance 10s with +12.5 MB recv (10.0 Mbps down) and +2.5 MB sent (2.0 Mbps up)
        nanoClock.addAndGet(10_000_000_000L);
        snapshotRef.set(new SystemMetricsSnapshot(
                "DESKTOP-123",
                "Microsoft Windows 11 Pro 24H2",
                48.0,
                65.0,
                true,
                "Wi-Fi",
                "192.168.1.45",
                112_500_000L,
                27_500_000L));

        Map<String, Object> second = collector.collectTelemetryPayload();
        assertThat(second.get("downloadBandwidthMbps")).isEqualTo(10.0);
        assertThat(second.get("uploadBandwidthMbps")).isEqualTo(2.0);
        assertThat(second.get("networkBandwidth")).isEqualTo(12.0);

        // Counter reset drops counters below previous baseline -> null instead of negative/bogus rate
        nanoClock.addAndGet(10_000_000_000L);
        snapshotRef.set(new SystemMetricsSnapshot(
                "DESKTOP-123",
                "Microsoft Windows 11 Pro 24H2",
                20.0,
                50.0,
                true,
                "Wi-Fi",
                "192.168.1.45",
                1_000L,
                500L));

        Map<String, Object> reset = collector.collectTelemetryPayload();
        assertThat(reset.get("downloadBandwidthMbps")).isNull();
        assertThat(reset.get("uploadBandwidthMbps")).isNull();

        // Verify valid JSON serialization
        String json = new ObjectMapper().writeValueAsString(second);
        assertThat(json).contains("\"platform\":\"WINDOWS\"");
    }

    @Test
    void parsesWindowsPingOutputAndHandlesOfflineInterface() {
        String zeroLoss = """
                Pinging 1.1.1.1 with 32 bytes of data:
                Reply from 1.1.1.1: bytes=32 time=14ms TTL=56
                Ping statistics for 1.1.1.1:
                    Packets: Sent = 3, Received = 3, Lost = 0 (0% loss),
                """;
        assertThat(WindowsPingProbe.parsePacketLossOutput(zeroLoss)).isEqualTo(0.0);

        String partialLoss = "    Packets: Sent = 3, Received = 2, Lost = 1 (33% loss),";
        assertThat(WindowsPingProbe.parsePacketLossOutput(partialLoss)).isEqualTo(33.0);

        assertThat(WindowsPingProbe.parsePacketLossOutput("General failure.")).isNull();

        CollectorConfig config = new CollectorConfig(
                "http://192.168.1.25:8081",
                "token",
                null,
                null,
                null,
                10_000L,
                true,
                "1.1.1.1",
                3,
                1000);

        WindowsTelemetryCollector offlineCollector = new WindowsTelemetryCollector(
                config,
                ignored -> new SystemMetricsSnapshot(
                        "WIN-OFFLINE",
                        "Windows 11",
                        12.0,
                        40.0,
                        false,
                        "none",
                        "0.0.0.0",
                        0L,
                        0L),
                new WindowsPingProbe(),
                () -> 1_000_000_000L,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        Map<String, Object> offlinePayload = offlineCollector.collectTelemetryPayload();
        assertThat(offlinePayload.get("deviceStatus")).isEqualTo("OFFLINE");
        assertThat(offlinePayload.get("packetLoss")).isNull();
        assertThat(offlinePayload.get("networkBandwidth")).isNull();
    }

    @Test
    void rejectsMissingServerUrlOrToken() {
        assertThatThrownBy(() -> new CollectorConfig("", "tok", null, null, null, 10_000L, true, "1.1.1.1", 3, 1000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CollectorConfig("http://192.168.1.2:8081", " ", null, null, null, 10_000L, true, "1.1.1.1", 3, 1000))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
