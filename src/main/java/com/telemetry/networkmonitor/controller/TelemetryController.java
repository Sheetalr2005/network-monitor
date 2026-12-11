package com.telemetry.networkmonitor.controller;

import com.telemetry.networkmonitor.dto.DeviceRegistrationRequest;
import com.telemetry.networkmonitor.dto.DeviceRegistrationResponse;
import com.telemetry.networkmonitor.dto.TelemetryHistoryEntry;
import com.telemetry.networkmonitor.dto.TelemetryIngestRequest;
import com.telemetry.networkmonitor.dto.TelemetryIngestionRequest;
import com.telemetry.networkmonitor.exception.TelemetryIngestionException;
import com.telemetry.networkmonitor.model.DevicePlatform;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryAlert;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.model.TelemetryStatistics;
import com.telemetry.networkmonitor.service.AnomalyDetectionService;
import com.telemetry.networkmonitor.service.TelemetryProcessingService;
import com.telemetry.networkmonitor.service.TelemetryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * REST endpoints exposing multi-device registration, telemetry ingestion, device snapshots,
 * per-device rolling history, aggregated statistics, and device-specific anomaly alerts.
 */
@RestController
@RequestMapping("/api")
public class TelemetryController {

    private static final String DEVICE_ID_REGEX = "^[A-Za-z0-9_-]{1,64}$";
    private static final String DEVICE_ID_MESSAGE =
            "Device ID must be 1-64 characters and contain only letters, numbers, hyphens, or underscores";
    private static final java.util.regex.Pattern IPV4_PATTERN = java.util.regex.Pattern.compile(
            "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$");

    private final TelemetryService telemetryService;
    private final TelemetryProcessingService telemetryProcessingService;
    private final AnomalyDetectionService anomalyDetectionService;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    public TelemetryController(
            TelemetryService telemetryService,
            TelemetryProcessingService telemetryProcessingService,
            AnomalyDetectionService anomalyDetectionService) {
        this(
                telemetryService,
                telemetryProcessingService,
                anomalyDetectionService,
                JsonMapper.builder().build(),
                Validation.buildDefaultValidatorFactory().getValidator());
    }

    @Autowired
    public TelemetryController(
            TelemetryService telemetryService,
            TelemetryProcessingService telemetryProcessingService,
            AnomalyDetectionService anomalyDetectionService,
            ObjectMapper objectMapper,
            Validator validator) {
        this.telemetryService = Objects.requireNonNull(telemetryService, "TelemetryService must not be null");
        this.telemetryProcessingService = Objects.requireNonNull(
                telemetryProcessingService, "TelemetryProcessingService must not be null");
        this.anomalyDetectionService = Objects.requireNonNull(
                anomalyDetectionService, "AnomalyDetectionService must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");
        this.validator = Objects.requireNonNull(validator, "Validator must not be null");
    }

    /**
     * Registers or reconnects a monitored device on the local telemetry hub.
     */
    @PostMapping("/devices/register")
    public ResponseEntity<DeviceRegistrationResponse> registerDevice(
            @Valid @RequestBody DeviceRegistrationRequest request,
            HttpServletRequest httpRequest) {
        String resolvedIp = resolveIpv4Address(request.getIpAddress(), httpRequest);
        return ResponseEntity.ok(telemetryService.registerDevice(request, resolvedIp));
    }

    /**
     * Explicitly disconnects a monitored device (e.g., when a phone user presses DISCONNECT).
     */
    @PostMapping("/devices/{id}/disconnect")
    public ResponseEntity<DeviceRegistrationResponse> disconnectDevice(
            @PathVariable @Pattern(regexp = DEVICE_ID_REGEX, message = DEVICE_ID_MESSAGE) String id) {
        return ResponseEntity.ok(telemetryService.disconnectDevice(id));
    }

    /**
     * Explicitly marks a confirmed duplicate device record as superseded and removes it from
     * the active registry, preserving non-overlapping older history onto {@code canonicalDeviceId}
     * when supplied.
     */
    @PostMapping("/devices/{id}/supersede")
    public ResponseEntity<DeviceRegistrationResponse> supersedeDuplicateDevice(
            @PathVariable @Pattern(regexp = DEVICE_ID_REGEX, message = DEVICE_ID_MESSAGE) String id,
            @RequestParam(name = "canonicalDeviceId", required = false) String canonicalDeviceIdParam,
            @RequestBody(required = false) Map<String, String> body) {
        String canonicalDeviceId = canonicalDeviceIdParam;
        if ((canonicalDeviceId == null || canonicalDeviceId.isBlank()) && body != null) {
            canonicalDeviceId = body.get("canonicalDeviceId");
        }
        return ResponseEntity.ok(telemetryService.supersedeDevice(id, canonicalDeviceId));
    }

    /**
     * Ingests a validated telemetry snapshot.
     * In Render {@code ingest} mode, accepts {@link TelemetryIngestRequest} (with {@code X-API-Key}) and returns 202.
     * In local hub modes ({@code macos}, {@code mac-agent}, {@code sample}), accepts {@link TelemetryIngestionRequest}
     * (with {@code X-Agent-Token}) and returns the updated {@link TelemetryRecord}.
     */
    @PostMapping("/telemetry")
    public ResponseEntity<?> ingestTelemetry(
            @RequestBody(required = false) ObjectNode payload,
            HttpServletRequest httpRequest) {
        if (payload == null) {
            throw new TelemetryIngestionException("Telemetry payload must not be null");
        }
        if (TelemetryService.INGEST_SOURCE_MODE.equalsIgnoreCase(telemetryService.getSourceMode())) {
            TelemetryIngestRequest ingestRequest = objectMapper.treeToValue(payload, TelemetryIngestRequest.class);
            TelemetryRecord recorded = telemetryService.recordIngestedSample(ingestRequest);
            return ResponseEntity.accepted().body(Map.of(
                    "status", "ACCEPTED",
                    "deviceId", recorded.getDeviceId(),
                    "timestamp", recorded.getTimestamp() != null ? recorded.getTimestamp() : Instant.now()));
        }

        TelemetryIngestionRequest request = objectMapper.treeToValue(payload, TelemetryIngestionRequest.class);
        List<String> details = validator.validate(request).stream()
                .sorted(Comparator.comparing((ConstraintViolation<TelemetryIngestionRequest> v) ->
                        v.getPropertyPath().toString()).thenComparing(ConstraintViolation::getMessage))
                .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                .toList();
        if (!details.isEmpty()) {
            throw new TelemetryIngestionException("Telemetry payload validation failed", details);
        }
        TelemetryRecord record = toTelemetryRecord(request, httpRequest);
        return ResponseEntity.ok(telemetryService.ingestTelemetry(record));
    }

    /**
     * Returns all telemetry device snapshots currently tracked in memory.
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
        return ResponseEntity.ok(telemetryService.getDeviceById(id));
    }

    /**
     * Returns recent telemetry samples for a specific device in chronological order (bounded to 60).
     */
    @GetMapping("/devices/{id}/history")
    public ResponseEntity<List<TelemetryHistoryEntry>> getDeviceHistory(
            @PathVariable @Pattern(regexp = DEVICE_ID_REGEX, message = DEVICE_ID_MESSAGE) String id,
            @RequestParam(defaultValue = "60")
            @Min(value = 1, message = "History limit must be at least 1")
            @Max(value = TelemetryService.MAX_HISTORY_SAMPLES,
                    message = "History limit must not exceed " + TelemetryService.MAX_HISTORY_SAMPLES)
            int limit) {
        return ResponseEntity.ok(telemetryService.getDeviceHistory(id, limit));
    }

    /**
     * Returns aggregated statistics computed from the current telemetry snapshot.
     */
    @GetMapping("/statistics")
    public ResponseEntity<TelemetryStatistics> getStatistics() {
        return ResponseEntity.ok(telemetryProcessingService.calculateStatistics());
    }

    /**
     * Calculates and returns device-specific anomaly alerts, optionally filtered by device ID.
     */
    @GetMapping("/alerts")
    public ResponseEntity<List<TelemetryAlert>> getAlerts(
            @RequestParam(required = false)
            @Pattern(regexp = DEVICE_ID_REGEX, message = DEVICE_ID_MESSAGE) String deviceId) {
        List<TelemetryAlert> alerts = anomalyDetectionService.detectAnomalies();
        if (deviceId != null && !deviceId.isBlank()) {
            alerts = alerts.stream()
                    .filter(alert -> deviceId.equals(alert.getDeviceId()))
                    .toList();
        }
        return ResponseEntity.ok(alerts);
    }

    /**
     * Returns recent live telemetry samples for the primary MacBook (or requested deviceId)
     * in chronological order (bounded to at most 60).
     */
    @GetMapping("/history")
    public ResponseEntity<List<TelemetryHistoryEntry>> getHistory(
            @RequestParam(required = false)
            @Pattern(regexp = DEVICE_ID_REGEX, message = DEVICE_ID_MESSAGE) String deviceId,
            @RequestParam(defaultValue = "60")
            @Min(value = 1, message = "History limit must be at least 1")
            @Max(value = TelemetryService.MAX_HISTORY_SAMPLES,
                    message = "History limit must not exceed " + TelemetryService.MAX_HISTORY_SAMPLES)
            int limit) {
        if (deviceId != null && !deviceId.isBlank()) {
            return ResponseEntity.ok(telemetryService.getDeviceHistory(deviceId, limit));
        }
        return ResponseEntity.ok(telemetryService.getRecentHistory(limit));
    }

    private TelemetryRecord toTelemetryRecord(TelemetryIngestionRequest request, HttpServletRequest httpRequest) {
        String resolvedIp = resolveIpv4Address(request.getIpAddress(), httpRequest);
        Instant timestamp = request.getTimestamp() != null ? request.getTimestamp() : Instant.now();
        DeviceStatus status = request.getDeviceStatus() != null ? request.getDeviceStatus() : DeviceStatus.ONLINE;

        Double totalBandwidth = request.getNetworkBandwidth();
        if (totalBandwidth == null
                && request.getUploadBandwidthMbps() != null
                && request.getDownloadBandwidthMbps() != null) {
            totalBandwidth = Math.round((request.getUploadBandwidthMbps() + request.getDownloadBandwidthMbps()) * 100.0)
                    / 100.0;
        }

        TelemetryRecord record = new TelemetryRecord(
                request.getDeviceId().trim(),
                request.getDeviceName().trim(),
                resolvedIp,
                timestamp,
                request.getCpuUsage(),
                request.getMemoryUsage(),
                totalBandwidth,
                request.getPacketLoss(),
                status);
        record.setUploadBandwidthMbps(request.getUploadBandwidthMbps());
        record.setDownloadBandwidthMbps(request.getDownloadBandwidthMbps());
        record.setPlatform(request.getPlatform());
        record.setDeviceType(normalizeOptional(request.getDeviceType(), defaultDeviceType(request.getPlatform())));
        record.setOsVersion(normalizeOptional(request.getOsVersion(), null));
        record.setNetworkInterface(normalizeOptional(request.getNetworkInterface(), null));
        record.setBatteryLevel(request.getBatteryLevel());
        record.setCharging(request.getCharging());
        record.setNetworkConnectivity(normalizeOptional(request.getNetworkConnectivity(), null));
        record.setBackendLatencyMs(request.getBackendLatencyMs());
        record.setBrowserName(normalizeOptional(request.getBrowserName(), null));
        record.setBrowserVersion(normalizeOptional(request.getBrowserVersion(), null));
        record.setUserAgent(normalizeOptional(request.getUserAgent(), null));
        record.setLanguage(normalizeOptional(request.getLanguage(), null));
        record.setLanguages(request.getLanguages());
        record.setTimezone(normalizeOptional(request.getTimezone(), null));
        record.setScreenWidth(request.getScreenWidth());
        record.setScreenHeight(request.getScreenHeight());
        record.setAvailableScreenWidth(request.getAvailableScreenWidth());
        record.setAvailableScreenHeight(request.getAvailableScreenHeight());
        record.setViewportWidth(request.getViewportWidth());
        record.setViewportHeight(request.getViewportHeight());
        record.setDevicePixelRatio(request.getDevicePixelRatio());
        record.setScreenOrientation(normalizeOptional(request.getScreenOrientation(), null));
        record.setMaxTouchPoints(request.getMaxTouchPoints());
        record.setPageVisible(request.getPageVisible());
        record.setBrowserOnline(request.getBrowserOnline());
        record.setSessionUptimeSeconds(request.getSessionUptimeSeconds());
        record.setSuccessfulRequests(request.getSuccessfulRequests());
        record.setFailedRequests(request.getFailedRequests());
        record.setLastSuccessfulHeartbeat(request.getLastSuccessfulHeartbeat());
        record.setConnectionType(normalizeOptional(request.getConnectionType(), null));
        record.setEffectiveConnectionType(normalizeOptional(request.getEffectiveConnectionType(), null));
        record.setDownlinkMbps(request.getDownlinkMbps());
        record.setRttMs(request.getRttMs());
        record.setBatteryReason(normalizeOptional(request.getBatteryReason(), null));
        record.setConnectionApiSupported(request.getConnectionApiSupported());
        record.setBatteryApiSupported(request.getBatteryApiSupported());
        record.setWakeLockSupported(request.getWakeLockSupported());
        record.setWakeLockActive(request.getWakeLockActive());
        record.setSecureContext(request.getSecureContext());
        record.setBatteryChargingTimeSeconds(request.getBatteryChargingTimeSeconds());
        record.setBatteryDischargingTimeSeconds(request.getBatteryDischargingTimeSeconds());
        record.setDownlinkMaxMbps(request.getDownlinkMaxMbps());
        record.setSaveData(request.getSaveData());
        record.setDeviceMemoryGb(request.getDeviceMemoryGb());
        record.setHardwareConcurrency(request.getHardwareConcurrency());
        record.setProbeDownloadMbps(request.getProbeDownloadMbps());
        record.setProbeUploadMbps(request.getProbeUploadMbps());
        record.setProbeMeasuredAt(normalizeOptional(request.getProbeMeasuredAt(), null));
        record.setConnectionReason(normalizeOptional(request.getConnectionReason(), null));
        return record;
    }

    /**
     * Explicit, lightweight controlled download payload (max 1 MB) for manual Wi-Fi browser
     * throughput testing — never intended to represent system-wide device traffic.
     */
    @GetMapping(value = "/network-test/download", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> controlledDownloadProbe(
            @RequestParam(name = "bytes", defaultValue = "262144") @Min(1024) @Max(1048576) int bytes) {
        byte[] payload = new byte[bytes];
        for (int i = 0; i < payload.length; i += 64) {
            payload[i] = (byte) ((i / 64) & 0x7F);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentLength(payload.length)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(payload);
    }

    /**
     * Explicit, lightweight controlled upload endpoint (max 1 MB) for manual browser throughput testing.
     */
    @PostMapping("/network-test/upload")
    public ResponseEntity<Map<String, Object>> controlledUploadProbe(
            @RequestBody(required = false) byte[] payload) {
        int byteCount = payload != null ? payload.length : 0;
        if (byteCount > 1048576) {
            throw new TelemetryIngestionException(
                    "Speed-test upload payload must not exceed 1048576 bytes",
                    List.of("payload exceeds 1048576 bytes"));
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of(
                        "receivedBytes", byteCount,
                        "timestamp", Instant.now().toString()));
    }

    private static String resolveIpv4Address(String explicitIp, HttpServletRequest request) {
        if (explicitIp != null && !explicitIp.isBlank()) {
            return explicitIp.trim();
        }
        String remoteAddr = request != null ? request.getRemoteAddr() : null;
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return "127.0.0.1";
        }
        String candidate = remoteAddr.trim();
        if ("0:0:0:0:0:0:0:1".equals(candidate) || "::1".equals(candidate)) {
            return "127.0.0.1";
        }
        if (candidate.startsWith("::ffff:")) {
            candidate = candidate.substring(7);
        }
        return IPV4_PATTERN.matcher(candidate).matches() ? candidate : "127.0.0.1";
    }

    private static String normalizeOptional(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }

    private static String defaultDeviceType(DevicePlatform platform) {
        if (platform == null) {
            return null;
        }
        return switch (platform) {
            case MACOS -> "MACBOOK";
            case WINDOWS -> "LAPTOP";
            case IOS, ANDROID -> "PHONE";
            case IPADOS -> "TABLET";
            case OTHER -> "DEVICE";
        };
    }
}
