package com.telemetry.networkmonitor.controller;

import com.telemetry.networkmonitor.dto.HealthResponse;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.service.AnomalyDetectionService;
import com.telemetry.networkmonitor.service.TelemetryService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Lightweight REST endpoint reporting application health and live multi-device telemetry counts.
 */
@RestController
@RequestMapping("/api")
public class HealthController {

    private final TelemetryService telemetryService;
    private final AnomalyDetectionService anomalyDetectionService;
    private final String applicationName;

    public HealthController(
            TelemetryService telemetryService,
            AnomalyDetectionService anomalyDetectionService,
            @Value("${spring.application.name:network-monitor}") String applicationName) {
        this.telemetryService = Objects.requireNonNull(telemetryService, "TelemetryService must not be null");
        this.anomalyDetectionService = Objects.requireNonNull(
                anomalyDetectionService, "AnomalyDetectionService must not be null");
        this.applicationName = Objects.requireNonNull(applicationName, "Application name must not be null");
    }

    /**
     * Returns current application health status and live telemetry counts.
     */
    @GetMapping("/health")
    public ResponseEntity<HealthResponse> getHealth() {
        List<TelemetryRecord> devices = telemetryService.getLoadedRecords();
        int loadedDevices = devices.size();
        int onlineDevices = (int) devices.stream()
                .filter(d -> d.getDeviceStatus() == DeviceStatus.ONLINE
                        || d.getDeviceStatus() == DeviceStatus.DEGRADED)
                .count();
        int offlineDevices = (int) devices.stream()
                .filter(d -> d.getDeviceStatus() == DeviceStatus.OFFLINE)
                .count();
        int activeAlerts = anomalyDetectionService.detectAnomalies().size();
        HealthResponse response = new HealthResponse(
                "UP",
                applicationName,
                loadedDevices,
                activeAlerts,
                Instant.now(),
                telemetryService.getSourceMode(),
                onlineDevices,
                offlineDevices);
        return ResponseEntity.ok(response);
    }
}
