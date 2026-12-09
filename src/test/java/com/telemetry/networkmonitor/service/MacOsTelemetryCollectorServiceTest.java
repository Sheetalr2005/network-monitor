package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.config.MacBookMonitoringProperties;
import com.telemetry.networkmonitor.exception.TelemetryIngestionException;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.service.SystemCommandExecutor.CommandResult;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MacOsTelemetryCollectorServiceTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-07T10:00:00Z");

    private static final String SAMPLE_MEMSIZE = "8589934592\n";
    private static final String SAMPLE_VM_STAT = """
            Mach Virtual Memory Statistics: (page size of 16384 bytes)
            Pages free:                                     3812.
            Pages active:                                  90000.
            Pages inactive:                                89000.
            Pages wired down:                             120000.
            Pages occupied by compressor:                   52144.
            """;

    private static final String ACTIVE_IFCONFIG = """
            en0: flags=8863<UP,BROADCAST,SMART,RUNNING,SIMPLEX,MULTICAST> mtu 1500
            \tether 2e:d7:38:d5:a4:ba
            \tinet6 fe80::1%en0 prefixlen 64 scopeid 0xb
            \tinet 192.168.1.42 netmask 0xffffff00 broadcast 192.168.1.255
            \tstatus: active
            """;

    private static final String INACTIVE_IFCONFIG = """
            en0: flags=8863<UP,BROADCAST,SMART,RUNNING,SIMPLEX,MULTICAST> mtu 1500
            \tether 2e:d7:38:d5:a4:ba
            \tstatus: inactive
            """;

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
    void collectsMacBookMetricsAndLeavesThroughputUnavailableOnFirstSample() {
        AtomicLong nanoClock = new AtomicLong(1_000_000_000L);
        MacBookMonitoringProperties props = defaultProperties();

        SystemCommandExecutor executor = command -> switch (command.get(0)) {
            case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
            case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
            case "ifconfig" -> new CommandResult(true, 0, ACTIVE_IFCONFIG);
            case "netstat" -> new CommandResult(true, 0, netstatOutput(1_000_000L, 500_000L));
            case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
            default -> new CommandResult(false, 1, "");
        };

        MacOsTelemetryCollectorService collector = new MacOsTelemetryCollectorService(
                props,
                executor,
                () -> 0.425,
                nanoClock::get,
                () -> "Sheetals-MacBook-Air.local",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        TelemetryRecord snapshot = collector.collectSnapshot();

        assertThat(snapshot.getDeviceId()).isEqualTo("SHEETALS-MACBOOK-AIR");
        assertThat(snapshot.getDeviceName()).isEqualTo("Sheetals-MacBook-Air");
        assertThat(snapshot.getIpAddress()).isEqualTo("192.168.1.42");
        assertThat(snapshot.getTimestamp()).isEqualTo(FIXED_TIME);
        assertThat(snapshot.getCpuUsage()).isEqualTo(42.5);
        assertThat(snapshot.getMemoryUsage()).isEqualTo(50.0);
        assertThat(snapshot.getUploadBandwidthMbps()).isNull();
        assertThat(snapshot.getDownloadBandwidthMbps()).isNull();
        assertThat(snapshot.getNetworkBandwidth()).isNull();
        assertThat(snapshot.getPacketLoss()).isEqualTo(0.0);
        assertThat(snapshot.getDeviceStatus()).isEqualTo(DeviceStatus.ONLINE);
    }

    @Test
    void computesUploadAndDownloadMbpsFromByteCounterDeltasAndHandlesCounterReset() {
        AtomicLong nanoClock = new AtomicLong(10_000_000_000L);
        AtomicLong ibytes = new AtomicLong(100_000_000L);
        AtomicLong obytes = new AtomicLong(50_000_000L);

        SystemCommandExecutor executor = command -> switch (command.get(0)) {
            case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
            case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
            case "ifconfig" -> new CommandResult(true, 0, ACTIVE_IFCONFIG);
            case "netstat" -> new CommandResult(true, 0, netstatOutput(ibytes.get(), obytes.get()));
            case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
            default -> new CommandResult(false, 1, "");
        };

        MacOsTelemetryCollectorService collector = new MacOsTelemetryCollectorService(
                defaultProperties(),
                executor,
                () -> 0.25,
                nanoClock::get,
                () -> "My-MacBook.local",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        // Sample 1: establishes baseline
        TelemetryRecord first = collector.collectSnapshot();
        assertThat(first.getNetworkBandwidth()).isNull();

        // Sample 2: +10 seconds, +12.5 MB downloaded (10.0 Mbps), +2.5 MB uploaded (2.0 Mbps)
        nanoClock.addAndGet(10_000_000_000L);
        ibytes.addAndGet(12_500_000L);
        obytes.addAndGet(2_500_000L);

        TelemetryRecord second = collector.collectSnapshot();
        assertThat(second.getDownloadBandwidthMbps()).isEqualTo(10.0);
        assertThat(second.getUploadBandwidthMbps()).isEqualTo(2.0);
        assertThat(second.getNetworkBandwidth()).isEqualTo(12.0);

        // Sample 3: simulated counter reset (counters drop below previous sample)
        nanoClock.addAndGet(10_000_000_000L);
        ibytes.set(1_000_000L);
        obytes.set(500_000L);

        TelemetryRecord resetSample = collector.collectSnapshot();
        assertThat(resetSample.getDownloadBandwidthMbps()).isNull();
        assertThat(resetSample.getUploadBandwidthMbps()).isNull();
        assertThat(resetSample.getNetworkBandwidth()).isNull();

        // Sample 4: recovers cleanly from reset baseline (+6.25 MB down = 5.0 Mbps over 10s)
        nanoClock.addAndGet(10_000_000_000L);
        ibytes.addAndGet(6_250_000L);
        obytes.addAndGet(1_250_000L);

        TelemetryRecord recovered = collector.collectSnapshot();
        assertThat(recovered.getDownloadBandwidthMbps()).isEqualTo(5.0);
        assertThat(recovered.getUploadBandwidthMbps()).isEqualTo(1.0);
        assertThat(recovered.getNetworkBandwidth()).isEqualTo(6.0);
    }

    @Test
    void handlesDisconnectedInterfaceWithoutProbingOrInventingPacketLoss() {
        AtomicInteger pingCalls = new AtomicInteger();

        SystemCommandExecutor executor = command -> switch (command.get(0)) {
            case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
            case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
            case "ifconfig" -> new CommandResult(true, 0, INACTIVE_IFCONFIG);
            case "ping" -> {
                pingCalls.incrementAndGet();
                yield new CommandResult(true, 0, "0.0% packet loss");
            }
            default -> new CommandResult(false, 1, "");
        };

        MacOsTelemetryCollectorService collector = new MacOsTelemetryCollectorService(
                defaultProperties(),
                executor,
                () -> 0.15,
                () -> 1_000_000_000L,
                () -> "Sheetals-MacBook-Air.local",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        TelemetryRecord snapshot = collector.collectSnapshot();

        assertThat(snapshot.getDeviceStatus()).isEqualTo(DeviceStatus.OFFLINE);
        assertThat(snapshot.getIpAddress()).isEqualTo("0.0.0.0");
        assertThat(snapshot.getNetworkBandwidth()).isNull();
        assertThat(snapshot.getUploadBandwidthMbps()).isNull();
        assertThat(snapshot.getDownloadBandwidthMbps()).isNull();
        assertThat(snapshot.getPacketLoss()).isNull();
        assertThat(pingCalls.get()).isZero();
    }

    @Test
    void handlesCommandFailuresAndPermissionDeniedPingSafely() {
        SystemCommandExecutor failingExecutor = command -> {
            if ("ifconfig".equals(command.get(0))) {
                return new CommandResult(true, 0, ACTIVE_IFCONFIG);
            }
            if ("ping".equals(command.get(0))) {
                return new CommandResult(false, 2, """
                        PING 1.1.1.1 (1.1.1.1): 56 data bytes
                        ping: sendto: Operation not permitted
                        2 packets transmitted, 0 packets received, 100.0% packet loss
                        """);
            }
            return new CommandResult(false, 1, "");
        };

        MacOsTelemetryCollectorService collector = new MacOsTelemetryCollectorService(
                defaultProperties(),
                failingExecutor,
                () -> -1.0,
                () -> 1_000_000_000L,
                () -> "   ",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        TelemetryRecord snapshot = collector.collectSnapshot();

        assertThat(snapshot.getDeviceName()).isEqualTo("macbook-local");
        assertThat(snapshot.getDeviceId()).isEqualTo("MACBOOK-LOCAL");
        assertThat(snapshot.getIpAddress()).isEqualTo("192.168.1.42");
        assertThat(snapshot.getCpuUsage()).isNull();
        assertThat(snapshot.getMemoryUsage()).isNull();
        assertThat(snapshot.getNetworkBandwidth()).isNull();
        assertThat(snapshot.getPacketLoss()).isNull();
        assertThat(snapshot.getDeviceStatus()).isEqualTo(DeviceStatus.ONLINE);
    }

    @Test
    void marksDeviceDegradedWhenPacketLossProbeReportsPartialLoss() {
        MacBookMonitoringProperties props = defaultProperties();
        props.setDeviceId("my_macbook_01");

        SystemCommandExecutor executor = command -> switch (command.get(0)) {
            case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
            case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
            case "ifconfig" -> new CommandResult(true, 0, ACTIVE_IFCONFIG);
            case "netstat" -> new CommandResult(true, 0, netstatOutput(1000L, 1000L));
            case "ping" -> new CommandResult(false, 2, "3 packets transmitted, 2 packets received, 33.3% packet loss\n");
            default -> new CommandResult(false, 1, "");
        };

        MacOsTelemetryCollectorService collector = new MacOsTelemetryCollectorService(
                props,
                executor,
                () -> 0.50,
                () -> 1_000_000_000L,
                () -> "Ignored-Host",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        TelemetryRecord snapshot = collector.collectSnapshot();

        assertThat(snapshot.getDeviceId()).isEqualTo("MY_MACBOOK_01");
        assertThat(snapshot.getPacketLoss()).isEqualTo(33.3);
        assertThat(snapshot.getDeviceStatus()).isEqualTo(DeviceStatus.DEGRADED);
    }

    @Test
    void telemetryServiceAcceptsLiveSnapshotWithUnavailableMetricsAndRejectsInvalidBounds() {
        TelemetryService telemetryService = new TelemetryService(JsonMapper.builder().build(), validator);

        TelemetryRecord liveWithNulls = new TelemetryRecord(
                "MACBOOK-01",
                "Sheetals-MacBook-Air",
                "192.168.1.42",
                FIXED_TIME,
                28.5,
                61.0,
                null,
                null,
                DeviceStatus.ONLINE);

        MacOsTelemetryCollectorService collector = new MacOsTelemetryCollectorService(
                defaultProperties(),
                command -> switch (command.get(0)) {
                    case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
                    case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
                    case "ifconfig" -> new CommandResult(true, 0, ACTIVE_IFCONFIG);
                    case "netstat" -> new CommandResult(true, 0, netstatOutput(1000L, 1000L));
                    case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
                    default -> new CommandResult(false, 1, "");
                },
                () -> 0.285,
                () -> 1_000_000_000L,
                () -> "Sheetals-MacBook-Air.local",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        MacOsTelemetryScheduler scheduler = new MacOsTelemetryScheduler(collector, telemetryService);
        scheduler.pollMacBookTelemetry();

        assertThat(telemetryService.getLoadedRecords()).hasSize(1);
        assertThat(telemetryService.getLoadedRecords().get(0).getDeviceId()).isEqualTo("SHEETALS-MACBOOK-AIR");

        telemetryService.updateLiveRecords(List.of(liveWithNulls));
        assertThat(telemetryService.getLoadedRecords()).containsExactly(liveWithNulls);

        TelemetryRecord invalidCpu = new TelemetryRecord(
                "MACBOOK-01",
                "Sheetals-MacBook-Air",
                "192.168.1.42",
                FIXED_TIME,
                105.0,
                61.0,
                null,
                null,
                DeviceStatus.ONLINE);

        assertThatThrownBy(() -> telemetryService.updateLiveRecords(List.of(invalidCpu)))
                .isInstanceOf(TelemetryIngestionException.class)
                .hasMessageContaining("cpuUsage");
    }

    @Test
    void passesDynamicCommandTimeoutToProbeExecutor() {
        MacBookMonitoringProperties props = defaultProperties();
        props.getPacketLossProbe().setCount(6);
        props.getPacketLossProbe().setTimeoutMs(1500);
        AtomicLong capturedTimeout = new AtomicLong();

        SystemCommandExecutor executor = new SystemCommandExecutor() {
            @Override
            public CommandResult execute(List<String> command) {
                return execute(command, DEFAULT_TIMEOUT_MS);
            }

            @Override
            public CommandResult execute(List<String> command, long timeoutMs) {
                if ("ping".equals(command.get(0))) {
                    capturedTimeout.set(timeoutMs);
                    return new CommandResult(true, 0, "6 packets transmitted, 6 packets received, 0.0% packet loss\n");
                }
                return switch (command.get(0)) {
                    case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
                    case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
                    case "ifconfig" -> new CommandResult(true, 0, ACTIVE_IFCONFIG);
                    case "netstat" -> new CommandResult(true, 0, netstatOutput(1000L, 1000L));
                    default -> new CommandResult(false, 1, "");
                };
            }
        };

        MacOsTelemetryCollectorService collector = new MacOsTelemetryCollectorService(
                props,
                executor,
                () -> 0.20,
                () -> 1_000_000_000L,
                () -> "Sheetals-MacBook-Air.local",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        collector.collectSnapshot();

        assertThat(capturedTimeout.get()).isEqualTo(props.getEffectiveProbeCommandTimeoutMs());
        assertThat(capturedTimeout.get()).isEqualTo(17_000L);
    }

    @Test
    void schedulerPreservesTransientSnapshotAndClearsStaleAfterRepeatedFailures() {
        TelemetryService telemetryService = new TelemetryService(JsonMapper.builder().build(), validator, "macos");
        AtomicInteger callCount = new AtomicInteger();
        AtomicReference<Instant> sampleClock = new AtomicReference<>(FIXED_TIME);

        MacOsTelemetryCollectorService flakyCollector = new MacOsTelemetryCollectorService(
                defaultProperties(),
                command -> switch (command.get(0)) {
                    case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
                    case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
                    case "ifconfig" -> new CommandResult(true, 0, ACTIVE_IFCONFIG);
                    case "netstat" -> new CommandResult(true, 0, netstatOutput(1000L, 1000L));
                    case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
                    default -> new CommandResult(false, 1, "");
                },
                () -> 0.30,
                () -> 1_000_000_000L,
                () -> "Sheetals-MacBook-Air.local",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC)) {
            @Override
            public synchronized TelemetryRecord collectSnapshot() {
                int current = callCount.incrementAndGet();
                if (current >= 2 && current <= 4) {
                    throw new IllegalStateException("transient failure #" + current);
                }
                if (current == 5) {
                    throw new IllegalStateException("failure #5");
                }
                TelemetryRecord base = super.collectSnapshot();
                TelemetryRecord copy = new TelemetryRecord(
                        base.getDeviceId(),
                        base.getDeviceName(),
                        base.getIpAddress(),
                        sampleClock.get(),
                        base.getCpuUsage(),
                        base.getMemoryUsage(),
                        base.getNetworkBandwidth(),
                        base.getPacketLoss(),
                        base.getDeviceStatus());
                copy.setUploadBandwidthMbps(base.getUploadBandwidthMbps());
                copy.setDownloadBandwidthMbps(base.getDownloadBandwidthMbps());
                return copy;
            }
        };

        MacOsTelemetryScheduler scheduler = new MacOsTelemetryScheduler(flakyCollector, telemetryService);

        // Call 1 succeeds -> 1 active record and 1 history sample recorded
        scheduler.pollMacBookTelemetry();
        assertThat(telemetryService.getLoadedRecords()).hasSize(1);
        assertThat(telemetryService.getRecentHistory(60)).hasSize(1);
        assertThat(telemetryService.getRecentHistory(60).get(0).getTimestamp()).isEqualTo(FIXED_TIME);
        assertThat(scheduler.getConsecutiveFailures()).isZero();

        // Calls 2 and 3 fail (transient < 3) -> valid snapshot and history preserved
        scheduler.pollMacBookTelemetry();
        scheduler.pollMacBookTelemetry();
        assertThat(scheduler.getConsecutiveFailures()).isEqualTo(2);
        assertThat(telemetryService.getLoadedRecords()).hasSize(1);
        assertThat(telemetryService.getRecentHistory(60)).hasSize(1);

        // Call 4 reaches MAX_CONSECUTIVE_FAILURES (3) -> active snapshot cleared, history preserved
        scheduler.pollMacBookTelemetry();
        assertThat(scheduler.getConsecutiveFailures()).isEqualTo(3);
        assertThat(telemetryService.getLoadedRecords()).isEmpty();
        assertThat(telemetryService.getRecentHistory(60)).hasSize(1);

        // Call 5 fails cleanly with empty active snapshot, Call 6 recovers and appends a new history sample
        scheduler.pollMacBookTelemetry();
        assertThat(telemetryService.getLoadedRecords()).isEmpty();
        assertThat(telemetryService.getRecentHistory(60)).hasSize(1);

        Instant recoveryTime = FIXED_TIME.plusSeconds(60);
        sampleClock.set(recoveryTime);
        scheduler.pollMacBookTelemetry();
        assertThat(scheduler.getConsecutiveFailures()).isZero();
        assertThat(telemetryService.getLoadedRecords()).hasSize(1);
        assertThat(telemetryService.getRecentHistory(60)).hasSize(2);
        assertThat(telemetryService.getRecentHistory(60).get(0).getTimestamp()).isEqualTo(FIXED_TIME);
        assertThat(telemetryService.getRecentHistory(60).get(1).getTimestamp()).isEqualTo(recoveryTime);
    }

    @Test
    void schedulerUsesFixedRateTenSecondIntervalAndSkipsOverlappingCollections() throws Exception {
        Scheduled scheduled = MacOsTelemetryScheduler.class
                .getMethod("pollMacBookTelemetry")
                .getAnnotation(Scheduled.class);

        assertThat(scheduled).isNotNull();
        assertThat(scheduled.fixedRateString()).isEqualTo("${telemetry.macbook.collection-interval-ms:10000}");
        assertThat(scheduled.initialDelayString()).isEqualTo("${telemetry.macbook.collection-interval-ms:10000}");
        assertThat(scheduled.fixedDelayString()).isEmpty();

        TelemetryService telemetryService = new TelemetryService(JsonMapper.builder().build(), validator, "macos");
        CountDownLatch firstPollStarted = new CountDownLatch(1);
        CountDownLatch allowFirstPollToFinish = new CountDownLatch(1);
        AtomicInteger totalCalls = new AtomicInteger();
        AtomicInteger concurrentCalls = new AtomicInteger();
        AtomicInteger maxConcurrentCalls = new AtomicInteger();

        MacOsTelemetryCollectorService slowCollector = new MacOsTelemetryCollectorService(
                defaultProperties(),
                command -> switch (command.get(0)) {
                    case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
                    case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
                    case "ifconfig" -> new CommandResult(true, 0, ACTIVE_IFCONFIG);
                    case "netstat" -> new CommandResult(true, 0, netstatOutput(1000L, 1000L));
                    case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
                    default -> new CommandResult(false, 1, "");
                },
                () -> 0.25,
                () -> 1_000_000_000L,
                () -> "Sheetals-MacBook-Air.local",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC)) {
            @Override
            public synchronized TelemetryRecord collectSnapshot() {
                int callNumber = totalCalls.incrementAndGet();
                int active = concurrentCalls.incrementAndGet();
                maxConcurrentCalls.accumulateAndGet(active, Math::max);
                try {
                    if (callNumber == 1) {
                        firstPollStarted.countDown();
                        if (!allowFirstPollToFinish.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Timed out waiting to release slow poll");
                        }
                    }
                    return super.collectSnapshot();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted during slow poll", ex);
                } finally {
                    concurrentCalls.decrementAndGet();
                }
            }
        };

        MacOsTelemetryScheduler scheduler = new MacOsTelemetryScheduler(slowCollector, telemetryService);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var slowFuture = executor.submit(scheduler::pollMacBookTelemetry);
            assertThat(firstPollStarted.await(3, TimeUnit.SECONDS)).isTrue();

            // Trigger an overlapping invocation while the slow collection is still running
            var overlappingFuture = executor.submit(scheduler::pollMacBookTelemetry);
            overlappingFuture.get(2, TimeUnit.SECONDS);

            assertThat(totalCalls.get()).isEqualTo(1);
            assertThat(maxConcurrentCalls.get()).isEqualTo(1);

            allowFirstPollToFinish.countDown();
            slowFuture.get(3, TimeUnit.SECONDS);

            assertThat(telemetryService.getRecentHistory(60)).hasSize(1);

            // Once finished, subsequent polls proceed normally
            scheduler.pollMacBookTelemetry();
            assertThat(totalCalls.get()).isEqualTo(2);
            assertThat(telemetryService.getRecentHistory(60)).hasSize(2);
        } finally {
            allowFirstPollToFinish.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void boundsCollectedDeviceNameTo128CharactersWhilePreservingFallback() {
        String veryLongHostname = "sheetals-macbook-air-" + "x".repeat(150) + ".local";
        MacOsTelemetryCollectorService longHostCollector = new MacOsTelemetryCollectorService(
                defaultProperties(),
                command -> switch (command.get(0)) {
                    case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
                    case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
                    case "ifconfig" -> new CommandResult(true, 0, ACTIVE_IFCONFIG);
                    case "netstat" -> new CommandResult(true, 0, netstatOutput(1000L, 1000L));
                    case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
                    default -> new CommandResult(false, 1, "");
                },
                () -> 0.25,
                () -> 1_000_000_000L,
                () -> veryLongHostname,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        TelemetryRecord longRecord = longHostCollector.collectSnapshot();
        assertThat(longRecord.getDeviceName()).hasSize(128);
        assertThat(longRecord.getDeviceName()).startsWith("sheetals-macbook-air-");
        assertThat(longRecord.getDeviceId()).hasSize(64);

        MacOsTelemetryCollectorService blankHostCollector = new MacOsTelemetryCollectorService(
                defaultProperties(),
                command -> switch (command.get(0)) {
                    case "sysctl" -> new CommandResult(true, 0, SAMPLE_MEMSIZE);
                    case "vm_stat" -> new CommandResult(true, 0, SAMPLE_VM_STAT);
                    case "ifconfig" -> new CommandResult(true, 0, ACTIVE_IFCONFIG);
                    case "netstat" -> new CommandResult(true, 0, netstatOutput(1000L, 1000L));
                    case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
                    default -> new CommandResult(false, 1, "");
                },
                () -> 0.25,
                () -> 1_000_000_000L,
                () -> ".local",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        TelemetryRecord fallbackRecord = blankHostCollector.collectSnapshot();
        assertThat(fallbackRecord.getDeviceName()).isEqualTo("macbook-local");
        assertThat(fallbackRecord.getDeviceId()).isEqualTo("MACBOOK-LOCAL");
    }

    private MacBookMonitoringProperties defaultProperties() {
        return new MacBookMonitoringProperties();
    }

    private String netstatOutput(long ibytes, long obytes) {
        return String.format("""
                Name       Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                en0        1500  <Link#11>   2e:d7:38:d5:a4:ba 67690250     0 %d 26125446     0 %d     0
                en0        1500  192.168.1/24  192.168.1.42     67690250     - %d 26125446     - %d     -
                """, ibytes, obytes, ibytes, obytes);
    }
}
