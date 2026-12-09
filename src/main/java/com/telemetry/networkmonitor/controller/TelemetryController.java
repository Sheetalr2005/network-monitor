package com.telemetry.networkmonitor.controller;

import com.telemetry.networkmonitor.dto.TelemetryHistoryEntry;
import com.telemetry.networkmonitor.dto.TelemetryIngestRequest;
import com.telemetry.networkmonitor.exception.DeviceNotFoundException;
import com.telemetry.networkmonitor.model.TelemetryAlert;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.model.TelemetryStatistics;
import com.telemetry.networkmonitor.service.AnomalyDetectionService;
import com.telemetry.networkmonitor.service.TelemetryProcessingService;
import com.telemetry.networkmonitor.service.TelemetryService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * REST endpoints exposing network telemetry devices, aggregated statistics, and anomaly alerts.
 */
@RestController
@RequestMapping("/api")
public class TelemetryController {

    private static final String DEVICE_ID_REGEX = "^[A-Za-z0-9_-]{1,64}$";
    private static final String DEVICE_ID_MESSAGE =
            "Device ID must be 1-64 characters and contain only letters, numbers, hyphens, or underscores";

    private final TelemetryService telemetryService;
    private final TelemetryProcessingService telemetryProcessingService;
    private final AnomalyDetectionService anomalyDetectionService;

    public TelemetryController(
            TelemetryService telemetryService,
            TelemetryProcessingService telemetryProcessingService,
            AnomalyDetectionService anomalyDetectionService) {
        this.telemetryService = Objects.requireNonNull(telemetryService, "TelemetryService must not be null");
        this.telemetryProcessingService = Objects.requireNonNull(
                telemetryProcessingService, "TelemetryProcessingService must not be null");
        this.anomalyDetectionService = Objects.requireNonNull(
                anomalyDetectionService, "AnomalyDetectionService must not be null");
    }

    /**
     * Returns all telemetry device snapshots currently loaded in memory.
     */
    @GetMapping("/devices")
    public ResponseEntity<List<TelemetryRecord>> getAllDevices() {
        return ResponseEntity.ok(telemetryService.getLoadedRecords());
    }

    /**
     * Returns a single telemetry device snapshot matching the requested device ID.
     */
    @GetMapping("/devices/{id}")
    public ResponseEntity<TelemetryRecord> getDeviceById(
            @PathVariable @Pattern(regexp = DEVICE_ID_REGEX, message = DEVICE_ID_MESSAGE) String id) {
        TelemetryRecord record = telemetryService.getLoadedRecords().stream()
                .filter(device -> id.equals(device.getDeviceId()))
                .findFirst()
                .orElseThrow(() -> new DeviceNotFoundException(id));

        return ResponseEntity.ok(record);
    }

    /**
     * Returns aggregated statistics computed from the current telemetry snapshot.
     */
    @GetMapping("/statistics")
    public ResponseEntity<TelemetryStatistics> getStatistics() {
        return ResponseEntity.ok(telemetryProcessingService.calculateStatistics());
    }

    /**
     * Calculates and returns anomaly alerts from the current telemetry snapshot.
     */
    @GetMapping("/alerts")
    public ResponseEntity<List<TelemetryAlert>> getAlerts() {
        return ResponseEntity.ok(anomalyDetectionService.detectAnomalies());
    }

    /**
     * Returns recent live MacBook telemetry samples in chronological order (bounded to at most 60).
     */
    @GetMapping("/history")
    public ResponseEntity<List<TelemetryHistoryEntry>> getHistory(
            @RequestParam(defaultValue = "60")
            @Min(value = 1, message = "History limit must be at least 1")
            @Max(value = TelemetryService.MAX_HISTORY_SAMPLES,
                    message = "History limit must not exceed " + TelemetryService.MAX_HISTORY_SAMPLES)
            int limit) {
        return ResponseEntity.ok(telemetryService.getRecentHistory(limit));
    }

    /**
     * Ingests a single MacBook telemetry snapshot when running in {@code ingest} mode.
     */
    @PostMapping("/telemetry")
    public ResponseEntity<Map<String, Object>> ingestTelemetry(
            @RequestBody(required = false) TelemetryIngestRequest request) {
        if (!TelemetryService.INGEST_SOURCE_MODE.equalsIgnoreCase(telemetryService.getSourceMode())) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "Telemetry ingestion is only available in 'ingest' mode");
        }
        TelemetryRecord recorded = telemetryService.recordIngestedSample(request);
        return ResponseEntity.accepted().body(Map.of(
                "status", "ACCEPTED",
                "deviceId", recorded.getDeviceId(),
                "timestamp", recorded.getTimestamp() != null ? recorded.getTimestamp() : Instant.now()));
    }
}
