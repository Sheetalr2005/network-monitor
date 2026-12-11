package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.config.TelemetryAgentProperties;
import com.telemetry.networkmonitor.dto.DeviceRegistrationRequest;
import com.telemetry.networkmonitor.dto.TelemetryIngestionRequest;
import com.telemetry.networkmonitor.model.DevicePlatform;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Remote agent scheduler used on MacBook 2 when {@code telemetry.source.mode=mac-agent}.
 * Collects local macOS telemetry and forwards it to the central backend over local Wi-Fi.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "telemetry.source.mode", havingValue = "mac-agent")
public class MacAgentTelemetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(MacAgentTelemetryScheduler.class);

    private final MacOsTelemetryCollectorService collectorService;
    private final TelemetryAgentProperties agentProperties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final ReentrantLock pollLock = new ReentrantLock();
    private volatile boolean registered;

    public MacAgentTelemetryScheduler(
            MacOsTelemetryCollectorService collectorService,
            TelemetryAgentProperties agentProperties,
            ObjectMapper objectMapper) {
        this.collectorService = Objects.requireNonNull(collectorService);
        this.agentProperties = Objects.requireNonNull(agentProperties);
        this.objectMapper = Objects.requireNonNull(objectMapper);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1000L, agentProperties.getRequestTimeoutMs())))
                .build();
    }

    @PostConstruct
    public void validateAndStart() {
        if (agentProperties.getServerUrl() == null || agentProperties.getServerUrl().isBlank()) {
            throw new IllegalStateException(
                    "telemetry.agent.server-url must be configured when telemetry.source.mode=mac-agent");
        }
        if (agentProperties.getToken() == null || agentProperties.getToken().isBlank()) {
            throw new IllegalStateException(
                    "telemetry.agent.token must be configured when telemetry.source.mode=mac-agent");
        }
        pollAndSend();
    }

    @Scheduled(
            initialDelayString = "${telemetry.macbook.collection-interval-ms:10000}",
            fixedRateString = "${telemetry.macbook.collection-interval-ms:10000}")
    public void pollAndSend() {
        if (!pollLock.tryLock()) {
            return;
        }
        try {
            TelemetryRecord snapshot = collectorService.collectSnapshot();
            if (!registered) {
                registerDevice(snapshot);
            }
            sendTelemetry(snapshot);
        } catch (Exception ex) {
            log.warn("Mac agent transmission failed (will retry next interval): {}", ex.getMessage());
            registered = false;
        } finally {
            pollLock.unlock();
        }
    }

    private void registerDevice(TelemetryRecord snapshot) throws Exception {
        DeviceRegistrationRequest req = new DeviceRegistrationRequest();
        req.setDeviceId(snapshot.getDeviceId());
        req.setDeviceName(snapshot.getDeviceName());
        req.setPlatform(DevicePlatform.MACOS);
        req.setDeviceType("MACBOOK");
        req.setOsVersion(snapshot.getOsVersion());
        req.setIpAddress(snapshot.getIpAddress());
        req.setNetworkInterface(snapshot.getNetworkInterface());

        postJson("/api/devices/register", objectMapper.writeValueAsString(req));
        registered = true;
        log.info("Registered Mac agent '{}' ({}) with central backend {}",
                snapshot.getDeviceName(), snapshot.getDeviceId(), baseUrl());
    }

    private void sendTelemetry(TelemetryRecord snapshot) throws Exception {
        TelemetryIngestionRequest req = new TelemetryIngestionRequest();
        req.setDeviceId(snapshot.getDeviceId());
        req.setDeviceName(snapshot.getDeviceName());
        req.setPlatform(DevicePlatform.MACOS);
        req.setDeviceType(snapshot.getDeviceType());
        req.setOsVersion(snapshot.getOsVersion());
        req.setIpAddress(snapshot.getIpAddress());
        req.setNetworkInterface(snapshot.getNetworkInterface());
        req.setTimestamp(snapshot.getTimestamp());
        req.setCpuUsage(snapshot.getCpuUsage());
        req.setMemoryUsage(snapshot.getMemoryUsage());
        req.setNetworkBandwidth(snapshot.getNetworkBandwidth());
        req.setUploadBandwidthMbps(snapshot.getUploadBandwidthMbps());
        req.setDownloadBandwidthMbps(snapshot.getDownloadBandwidthMbps());
        req.setPacketLoss(snapshot.getPacketLoss());
        req.setNetworkConnectivity(snapshot.getNetworkConnectivity());
        req.setDeviceStatus(snapshot.getDeviceStatus());

        postJson("/api/telemetry", objectMapper.writeValueAsString(req));
        log.debug("Sent Mac agent telemetry for {} (down={} Mbps, up={} Mbps)",
                snapshot.getDeviceId(), snapshot.getDownloadBandwidthMbps(), snapshot.getUploadBandwidthMbps());
    }

    private void postJson(String path, String jsonBody) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + path))
                .timeout(Duration.ofMillis(Math.max(1000L, agentProperties.getRequestTimeoutMs())))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-Agent-Token", agentProperties.getToken().trim())
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException(
                    "HTTP " + response.statusCode() + " from " + path + ": " + response.body());
        }
    }

    private String baseUrl() {
        String raw = agentProperties.getServerUrl().trim();
        return raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
    }
}
