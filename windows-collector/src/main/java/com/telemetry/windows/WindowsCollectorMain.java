package com.telemetry.windows;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * CLI entrypoint for the standalone Windows OSHI telemetry collector.
 */
public class WindowsCollectorMain {

    private static final Logger log = LoggerFactory.getLogger(WindowsCollectorMain.class);

    public static void main(String[] args) throws Exception {
        CollectorConfig config = CollectorConfig.fromArgsAndEnv(args);
        WindowsTelemetryCollector collector = new WindowsTelemetryCollector(config);
        TelemetryHttpClient client = new TelemetryHttpClient(config);
        AtomicBoolean registered = new AtomicBoolean(false);

        log.info("Starting Windows telemetry collector -> {} (interval={} ms)",
                config.getServerUrl(), config.getCollectionIntervalMs());

        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutting down Windows telemetry collector...");
            scheduler.shutdownNow();
        }));

        Runnable tick = () -> {
            try {
                Map<String, Object> sample = collector.collectTelemetryPayload();
                if (!registered.get()) {
                    client.register(collector.buildRegistrationPayload(sample));
                    registered.set(true);
                    log.info("Registered Windows device '{}' ({})",
                            sample.get("deviceName"), sample.get("deviceId"));
                }
                client.sendTelemetry(sample);
                log.info("Sent telemetry [{}]: CPU={}%, RAM={}%, Down={} Mbps, Up={} Mbps, Loss={}%",
                        sample.get("deviceId"),
                        sample.get("cpuUsage"),
                        sample.get("memoryUsage"),
                        sample.get("downloadBandwidthMbps"),
                        sample.get("uploadBandwidthMbps"),
                        sample.get("packetLoss"));
            } catch (Exception ex) {
                log.warn("Failed to send Windows telemetry (will retry): {}", ex.getMessage());
                registered.set(false);
            }
        };

        scheduler.scheduleAtFixedRate(tick, 0, config.getCollectionIntervalMs(), TimeUnit.MILLISECONDS);
        Thread.currentThread().join();
    }
}
