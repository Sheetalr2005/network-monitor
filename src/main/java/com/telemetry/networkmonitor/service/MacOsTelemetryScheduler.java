package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Periodically polls real-time telemetry from the local MacBook when {@code telemetry.source.mode=macos}.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "telemetry.source.mode", havingValue = "macos")
public class MacOsTelemetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(MacOsTelemetryScheduler.class);
    static final int MAX_CONSECUTIVE_FAILURES = 3;

    private final MacOsTelemetryCollectorService collectorService;
    private final TelemetryService telemetryService;
    private final MacOsTelemetryPushService pushService;
    private final ReentrantLock pollLock = new ReentrantLock();
    private volatile int consecutiveFailures;

    public MacOsTelemetryScheduler(
            MacOsTelemetryCollectorService collectorService,
            TelemetryService telemetryService) {
        this(collectorService, telemetryService, (MacOsTelemetryPushService) null);
    }

    @Autowired
    public MacOsTelemetryScheduler(
            MacOsTelemetryCollectorService collectorService,
            TelemetryService telemetryService,
            ObjectProvider<MacOsTelemetryPushService> pushServiceProvider) {
        this(
                collectorService,
                telemetryService,
                pushServiceProvider != null ? pushServiceProvider.getIfAvailable() : null);
    }

    MacOsTelemetryScheduler(
            MacOsTelemetryCollectorService collectorService,
            TelemetryService telemetryService,
            MacOsTelemetryPushService pushService) {
        this.collectorService = Objects.requireNonNull(
                collectorService, "MacOsTelemetryCollectorService must not be null");
        this.telemetryService = Objects.requireNonNull(
                telemetryService, "TelemetryService must not be null");
        this.pushService = pushService;
    }

    /**
     * Collects the initial MacBook telemetry snapshot synchronously on startup so API endpoints
     * immediately have live data when the server starts listening.
     */
    @PostConstruct
    public void collectInitialSnapshot() {
        pollMacBookTelemetry();
    }

    /**
     * Collects a live MacBook telemetry snapshot on a fixed-rate schedule targeting the configured interval.
     * Overlapping invocations are skipped cleanly if a prior collection is still running.
     * Transient failures preserve the last valid snapshot; once {@value #MAX_CONSECUTIVE_FAILURES}
     * consecutive failures occur, stale telemetry is cleared so outdated readings are not served indefinitely.
     */
    @Scheduled(
            initialDelayString = "${telemetry.macbook.collection-interval-ms:10000}",
            fixedRateString = "${telemetry.macbook.collection-interval-ms:10000}")
    public void pollMacBookTelemetry() {
        if (!pollLock.tryLock()) {
            log.debug("Skipping MacBook telemetry poll because a previous collection is still in progress");
            return;
        }
        try {
            TelemetryRecord snapshot = collectorService.collectSnapshot();
            telemetryService.recordMacBookSample(snapshot);
            consecutiveFailures = 0;
            if (pushService != null) {
                pushService.pushSampleAsync(snapshot);
            }
            log.debug("Collected MacBook telemetry snapshot for {} ({})",
                    snapshot.getDeviceId(), snapshot.getDeviceStatus());
        } catch (RuntimeException ex) {
            consecutiveFailures++;
            log.warn("Failed to collect MacBook telemetry snapshot (attempt {}/{}): {}",
                    consecutiveFailures, MAX_CONSECUTIVE_FAILURES, ex.getMessage());
            if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES
                    && !telemetryService.getLoadedRecords().isEmpty()) {
                clearStaleTelemetrySafely();
            }
        } finally {
            pollLock.unlock();
        }
    }

    int getConsecutiveFailures() {
        return consecutiveFailures;
    }

    private void clearStaleTelemetrySafely() {
        try {
            telemetryService.updateLiveRecords(List.of());
            log.warn("Cleared stale MacBook telemetry after {} consecutive collection failures",
                    consecutiveFailures);
        } catch (RuntimeException clearEx) {
            log.warn("Failed to clear stale MacBook telemetry: {}", clearEx.getMessage());
        }
    }
}
