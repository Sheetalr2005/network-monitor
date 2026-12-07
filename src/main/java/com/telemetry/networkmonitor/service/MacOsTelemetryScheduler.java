package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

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
    private int consecutiveFailures;

    public MacOsTelemetryScheduler(
            MacOsTelemetryCollectorService collectorService,
            TelemetryService telemetryService) {
        this.collectorService = Objects.requireNonNull(
                collectorService, "MacOsTelemetryCollectorService must not be null");
        this.telemetryService = Objects.requireNonNull(
                telemetryService, "TelemetryService must not be null");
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
     * Collects a live MacBook telemetry snapshot at the configured interval.
     * Transient failures preserve the last valid snapshot; once {@value #MAX_CONSECUTIVE_FAILURES}
     * consecutive failures occur, stale telemetry is cleared so outdated readings are not served indefinitely.
     */
    @Scheduled(
            initialDelayString = "${telemetry.macbook.collection-interval-ms:10000}",
            fixedDelayString = "${telemetry.macbook.collection-interval-ms:10000}")
    public synchronized void pollMacBookTelemetry() {
        try {
            TelemetryRecord snapshot = collectorService.collectSnapshot();
            telemetryService.recordMacBookSample(snapshot);
            consecutiveFailures = 0;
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
