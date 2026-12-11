package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.config.MultiDeviceProperties;
import com.telemetry.networkmonitor.dto.DeviceRegistrationRequest;
import com.telemetry.networkmonitor.dto.DeviceRegistrationResponse;
import com.telemetry.networkmonitor.dto.TelemetryHistoryEntry;
import com.telemetry.networkmonitor.dto.TelemetryIngestRequest;
import com.telemetry.networkmonitor.exception.DeviceNotFoundException;
import com.telemetry.networkmonitor.exception.TelemetryIngestionException;
import com.telemetry.networkmonitor.model.DevicePlatform;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.annotation.PostConstruct;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe registry and validation service managing multi-device telemetry snapshots,
 * independent per-device rolling history, device registration, and offline timeout detection.
 */
@Service
public class TelemetryService {

    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);

    public static final String DEFAULT_SAMPLE_RESOURCE = "data/sample-telemetry.json";
    public static final String SAMPLE_SOURCE_MODE = "sample";
    public static final String MACOS_SOURCE_MODE = "macos";
    public static final String MAC_AGENT_SOURCE_MODE = "mac-agent";
    public static final String INGEST_SOURCE_MODE = "ingest";
    public static final int MAX_HISTORY_SAMPLES = 60;
    public static final Duration INGEST_STALE_TIMEOUT = Duration.ofSeconds(45);
    private static final TypeReference<List<TelemetryRecord>> TELEMETRY_LIST_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final String sourceMode;
    private final MultiDeviceProperties multiDeviceProperties;
    private final Clock clock;

    private final AtomicReference<List<TelemetryRecord>> sampleRecords = new AtomicReference<>(List.of());
    private final AtomicReference<IngestSnapshotState> ingestSnapshotState = new AtomicReference<>(IngestSnapshotState.EMPTY);
    private final Deque<TelemetryHistoryEntry> ingestHistory = new ArrayDeque<>(MAX_HISTORY_SAMPLES);
    private final Object ingestHistoryLock = new Object();
    private final Map<String, DeviceState> deviceRegistry = new ConcurrentHashMap<>();
    private volatile String primaryMacDeviceId;

    public TelemetryService(ObjectMapper objectMapper, Validator validator) {
        this(objectMapper, validator, SAMPLE_SOURCE_MODE, new MultiDeviceProperties(), Clock.systemUTC());
    }

    public TelemetryService(ObjectMapper objectMapper, Validator validator, String sourceMode) {
        this(objectMapper, validator, sourceMode, new MultiDeviceProperties(), Clock.systemUTC());
    }

    public TelemetryService(ObjectMapper objectMapper, Validator validator, String sourceMode, Clock clock) {
        this(objectMapper, validator, sourceMode, new MultiDeviceProperties(), clock);
    }

    public TelemetryService(
            ObjectMapper objectMapper,
            Validator validator,
            String sourceMode,
            MultiDeviceProperties multiDeviceProperties,
            Clock clock) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");
        this.validator = Objects.requireNonNull(validator, "Validator must not be null");
        this.sourceMode = normalizeAndValidateSourceMode(sourceMode);
        this.multiDeviceProperties = Objects.requireNonNull(
                multiDeviceProperties, "MultiDeviceProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "Clock must not be null");
    }

    @Autowired
    public TelemetryService(
            ObjectMapper objectMapper,
            Validator validator,
            @Value("${telemetry.source.mode:sample}") String sourceMode,
            ObjectProvider<MultiDeviceProperties> multiDevicePropertiesProvider) {
        this(
                objectMapper,
                validator,
                sourceMode,
                multiDevicePropertiesProvider.getIfAvailable(MultiDeviceProperties::new),
                Clock.systemUTC());
    }

    private String normalizeAndValidateSourceMode(String rawSourceMode) {
        if (rawSourceMode == null || rawSourceMode.isBlank()) {
            throw new IllegalStateException(
                    "telemetry.source.mode must not be blank; expected 'sample', 'macos', 'mac-agent', or 'ingest'");
        }
        String normalized = rawSourceMode.trim().toLowerCase(Locale.ROOT);
        if (!SAMPLE_SOURCE_MODE.equals(normalized)
                && !MACOS_SOURCE_MODE.equals(normalized)
                && !MAC_AGENT_SOURCE_MODE.equals(normalized)
                && !INGEST_SOURCE_MODE.equals(normalized)) {
            throw new IllegalStateException(
                    "Invalid telemetry.source.mode '" + rawSourceMode
                            + "'; expected 'sample', 'macos', 'mac-agent', or 'ingest'");
        }
        return normalized;
    }

    /**
     * Loads the default sample telemetry dataset at startup when running in {@code sample} mode.
     */
    @PostConstruct
    public void init() {
        if (SAMPLE_SOURCE_MODE.equalsIgnoreCase(sourceMode)) {
            loadDefaultTelemetry();
        } else {
            log.info("TelemetryService initialized in '{}' mode; skipping static sample JSON preload", sourceMode);
        }
    }

    /**
     * Loads and stores telemetry records from {@value #DEFAULT_SAMPLE_RESOURCE}.
     */
    public List<TelemetryRecord> loadDefaultTelemetry() {
        return loadFromClasspath(DEFAULT_SAMPLE_RESOURCE);
    }

    /**
     * Loads, parses, and validates telemetry records from a classpath JSON resource.
     */
    public List<TelemetryRecord> loadFromClasspath(String resourcePath) {
        if (resourcePath == null || resourcePath.isBlank()) {
            throw new TelemetryIngestionException("Telemetry resource path must not be blank");
        }

        ClassPathResource resource = new ClassPathResource(resourcePath);
        if (!resource.exists()) {
            throw new TelemetryIngestionException("Telemetry resource not found: " + resourcePath);
        }

        try (InputStream inputStream = resource.getInputStream()) {
            List<TelemetryRecord> records = parseAndValidate(
                    () -> objectMapper.readValue(inputStream, TELEMETRY_LIST_TYPE));
            sampleRecords.set(List.copyOf(records));
            log.info("Loaded {} telemetry records from {}", records.size(), resourcePath);
            return records;
        } catch (IOException ex) {
            throw new TelemetryIngestionException("Failed to read telemetry resource: " + resourcePath, ex);
        }
    }

    /**
     * Parses and validates telemetry records from a raw JSON string without mutating stored state.
     */
    public List<TelemetryRecord> parseAndValidateJson(String json) {
        if (json == null || json.isBlank()) {
            throw new TelemetryIngestionException("Telemetry JSON content must not be blank");
        }

        return parseAndValidate(() -> objectMapper.readValue(json, TELEMETRY_LIST_TYPE));
    }

    public String getSourceMode() {
        return sourceMode;
    }

    /**
     * Returns an unmodifiable snapshot of all currently tracked devices, applying live offline
     * timeout detection without mutating static {@code sample} dataset records.
     */
    public List<TelemetryRecord> getLoadedRecords() {
        if (INGEST_SOURCE_MODE.equalsIgnoreCase(sourceMode)) {
            clearStaleIngestSnapshotIfExpired();
            return ingestSnapshotState.get().records();
        }
        if (SAMPLE_SOURCE_MODE.equalsIgnoreCase(sourceMode) && deviceRegistry.isEmpty()) {
            return sampleRecords.get();
        }

        Instant now = clock.instant();
        List<TelemetryRecord> result = new ArrayList<>();
        if (SAMPLE_SOURCE_MODE.equalsIgnoreCase(sourceMode)) {
            result.addAll(sampleRecords.get());
        }

        deviceRegistry.values().stream()
                .sorted(Comparator.comparing(DeviceState::registeredAt).thenComparing(DeviceState::deviceId))
                .map(state -> state.toEffectiveSnapshot(now, multiDeviceProperties.getOfflineTimeoutMs()))
                .filter(Objects::nonNull)
                .forEach(result::add);

        return List.copyOf(result);
    }

    /**
     * Finds a single device snapshot by ID, applying live offline timeout evaluation.
     */
    public TelemetryRecord getDeviceById(String deviceId) {
        return getLoadedRecords().stream()
                .filter(device -> deviceId.equals(device.getDeviceId()))
                .findFirst()
                .orElseThrow(() -> new DeviceNotFoundException(deviceId));
    }

    /**
     * Replaces active live snapshots (used by scheduler stale-clear or tests).
     * Preserves per-device history when an empty list is passed.
     */
    public void updateLiveRecords(List<TelemetryRecord> records) {
        Objects.requireNonNull(records, "Telemetry records must not be null");
        if (records.isEmpty()) {
            sampleRecords.set(List.of());
            deviceRegistry.values().forEach(DeviceState::clearLatestSnapshot);
            return;
        }
        validateLiveRecords(records);
        deviceRegistry.values().forEach(DeviceState::clearLatestSnapshot);
        for (TelemetryRecord record : records) {
            ingestLiveTelemetry(record, false);
        }
    }

    /**
     * Registers or reconnects a monitored device without overwriting other devices.
     * Existing telemetry history for the same device ID is preserved across reconnects.
     */
    public DeviceRegistrationResponse registerDevice(DeviceRegistrationRequest request, String resolvedIp) {
        Objects.requireNonNull(request, "DeviceRegistrationRequest must not be null");
        String deviceId = request.getDeviceId().trim();
        String deviceName = request.getDeviceName().trim();
        String ipAddress = (request.getIpAddress() != null && !request.getIpAddress().isBlank())
                ? request.getIpAddress().trim()
                : resolvedIp;
        Instant now = clock.instant();

        DeviceState state = deviceRegistry.compute(deviceId, (id, existing) -> {
            DeviceState target = existing != null ? existing : new DeviceState(id, now);
            target.register(
                    deviceName,
                    request.getPlatform(),
                    normalizeOptionalText(request.getDeviceType(), defaultDeviceType(request.getPlatform())),
                    normalizeOptionalText(request.getOsVersion(), null),
                    ipAddress,
                    normalizeOptionalText(request.getNetworkInterface(), null),
                    now);
            return target;
        });

        return new DeviceRegistrationResponse(
                state.deviceId(),
                state.deviceName(),
                state.platform(),
                state.deviceType(),
                state.osVersion(),
                state.ipAddress(),
                true,
                state.registeredAt(),
                state.lastSeen(),
                "Device registered and connected");
    }

    /**
     * Explicitly marks a device as disconnected (e.g., when a phone companion presses DISCONNECT)
     * so stale metrics are cleared and telemetry stops cleanly.
     */
    public DeviceRegistrationResponse disconnectDevice(String deviceId) {
        DeviceState state = deviceRegistry.get(deviceId);
        if (state == null) {
            throw new DeviceNotFoundException(deviceId);
        }
        Instant now = clock.instant();
        state.disconnect(now);
        return new DeviceRegistrationResponse(
                state.deviceId(),
                state.deviceName(),
                state.platform(),
                state.deviceType(),
                state.osVersion(),
                state.ipAddress(),
                false,
                state.registeredAt(),
                state.lastSeen(),
                "Device disconnected");
    }

    /**
     * Ingests a validated multi-device telemetry snapshot from any agent/companion app,
     * updating only that device's snapshot and appending to that device's independent history.
     */
    public TelemetryRecord ingestTelemetry(TelemetryRecord record) {
        Objects.requireNonNull(record, "Telemetry record must not be null");
        validateLiveRecords(List.of(record));
        return ingestLiveTelemetry(record, true);
    }

    /**
     * Validates an external Render ingest request DTO, converts it to a {@link TelemetryRecord},
     * and records it as the active snapshot and history entry in {@code ingest} mode.
     */
    public TelemetryRecord recordIngestedSample(TelemetryIngestRequest request) {
        if (request == null) {
            throw new TelemetryIngestionException("Telemetry payload must not be null");
        }

        List<String> errors = validator.validate(request).stream()
                .sorted(Comparator.comparing((ConstraintViolation<TelemetryIngestRequest> v) ->
                        v.getPropertyPath().toString()).thenComparing(ConstraintViolation::getMessage))
                .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                .toList();

        if (!errors.isEmpty()) {
            throw new TelemetryIngestionException(
                    "Telemetry validation failed with " + errors.size() + " error(s)",
                    errors);
        }

        TelemetryRecord record = request.toTelemetryRecord();
        recordMacBookSample(record);
        return record;
    }

    /**
     * Validates a live MacBook telemetry sample, updates the local MacBook's snapshot,
     * and appends the sample to its rolling {@value #MAX_HISTORY_SAMPLES}-sample history
     * when running in {@code macos} or {@code ingest} mode.
     */
    public void recordMacBookSample(TelemetryRecord sample) {
        Objects.requireNonNull(sample, "Telemetry sample must not be null");
        if (sample.getPlatform() == null) {
            sample.setPlatform(DevicePlatform.MACOS);
        }
        if (sample.getDeviceType() == null) {
            sample.setDeviceType("MACBOOK");
        }
        validateLiveRecords(List.of(sample));
        if (INGEST_SOURCE_MODE.equalsIgnoreCase(sourceMode)) {
            TelemetryRecord snapshot = copyRecord(sample);
            TelemetryHistoryEntry entry = TelemetryHistoryEntry.fromRecord(snapshot);
            synchronized (ingestHistoryLock) {
                ingestSnapshotState.set(new IngestSnapshotState(List.of(snapshot), clock.instant()));
                if (ingestHistory.size() >= MAX_HISTORY_SAMPLES) {
                    ingestHistory.removeFirst();
                }
                ingestHistory.addLast(entry);
            }
            return;
        }
        this.primaryMacDeviceId = sample.getDeviceId();
        boolean recordHistory = MACOS_SOURCE_MODE.equalsIgnoreCase(sourceMode);
        ingestLiveTelemetry(sample, recordHistory);
    }

    /**
     * In {@code ingest} mode, clears the active snapshot if the most recent sample is at least
     * {@link #INGEST_STALE_TIMEOUT} old while preserving historical samples.
     */
    public boolean clearStaleIngestSnapshotIfExpired() {
        if (!INGEST_SOURCE_MODE.equalsIgnoreCase(sourceMode)) {
            return false;
        }
        IngestSnapshotState current = ingestSnapshotState.get();
        if (current.records().isEmpty() || current.receivedAt() == null) {
            return false;
        }
        Duration elapsed = Duration.between(current.receivedAt(), clock.instant());
        if (elapsed.compareTo(INGEST_STALE_TIMEOUT) < 0) {
            return false;
        }
        boolean cleared = ingestSnapshotState.compareAndSet(current, IngestSnapshotState.EMPTY);
        if (cleared) {
            log.warn("Cleared stale ingested telemetry after {} seconds without a new sample",
                    elapsed.toSeconds());
        }
        return cleared;
    }

    Instant getLastIngestReceivedAt() {
        return ingestSnapshotState.get().receivedAt();
    }

    /**
     * Returns up to {@code limit} most recent telemetry history entries for the primary
     * MacBook (or first device with history) in chronological order.
     */
    public List<TelemetryHistoryEntry> getRecentHistory(int limit) {
        validateHistoryLimit(limit);

        if (INGEST_SOURCE_MODE.equalsIgnoreCase(sourceMode)) {
            synchronized (ingestHistoryLock) {
                int size = ingestHistory.size();
                if (size == 0) {
                    return List.of();
                }
                int skip = Math.max(0, size - limit);
                List<TelemetryHistoryEntry> result = new ArrayList<>(Math.min(size, limit));
                int index = 0;
                for (TelemetryHistoryEntry entry : ingestHistory) {
                    if (index >= skip) {
                        result.add(entry);
                    }
                    index++;
                }
                return List.copyOf(result);
            }
        }

        if (SAMPLE_SOURCE_MODE.equalsIgnoreCase(sourceMode) && deviceRegistry.isEmpty()) {
            return List.of();
        }

        DeviceState target = resolvePrimaryHistoryDevice();
        if (target == null) {
            return List.of();
        }
        return target.getRecentHistory(limit);
    }

    private record IngestSnapshotState(List<TelemetryRecord> records, Instant receivedAt) {
        static final IngestSnapshotState EMPTY = new IngestSnapshotState(List.of(), null);
    }

    /**
     * Returns up to {@code limit} most recent telemetry history entries for a specific device ID
     * in chronological order (oldest to newest).
     */
    public List<TelemetryHistoryEntry> getDeviceHistory(String deviceId, int limit) {
        validateHistoryLimit(limit);

        DeviceState state = deviceRegistry.get(deviceId);
        if (state != null) {
            return state.getRecentHistory(limit);
        }

        boolean existsInSamples = sampleRecords.get().stream()
                .anyMatch(record -> deviceId.equals(record.getDeviceId()));
        if (existsInSamples) {
            return List.of();
        }

        throw new DeviceNotFoundException(deviceId);
    }

    /**
     * Explicitly marks a confirmed duplicate device record as superseded and removes it from the
     * active device registry. Never infers duplicates from IP address alone; only removes the exact
     * device ID specified. If {@code canonicalDeviceId} is supplied, non-overlapping older history
     * samples are preserved onto that canonical device without overwriting its newer telemetry.
     */
    public DeviceRegistrationResponse supersedeDevice(String duplicateDeviceId, String canonicalDeviceId) {
        if (duplicateDeviceId == null || duplicateDeviceId.isBlank()) {
            throw new TelemetryIngestionException(
                    "Duplicate device ID must not be blank",
                    List.of("Duplicate device ID must not be blank"));
        }
        String dupId = duplicateDeviceId.trim();
        DeviceState duplicateState = deviceRegistry.get(dupId);
        if (duplicateState == null) {
            throw new DeviceNotFoundException(dupId);
        }

        String canonicalId = (canonicalDeviceId != null && !canonicalDeviceId.isBlank())
                ? canonicalDeviceId.trim()
                : null;
        if (canonicalId != null && canonicalId.equals(dupId)) {
            throw new TelemetryIngestionException(
                    "Canonical device ID must differ from superseded duplicate ID: " + dupId,
                    List.of("canonicalDeviceId must differ from duplicate device ID"));
        }

        Instant now = clock.instant();
        TelemetryRecord duplicateSnapshot = duplicateState.toEffectiveSnapshot(
                now, multiDeviceProperties.getOfflineTimeoutMs());

        int preservedSamples = 0;
        if (canonicalId != null) {
            DeviceState canonicalState = deviceRegistry.get(canonicalId);
            if (canonicalState == null) {
                throw new DeviceNotFoundException(canonicalId);
            }
            List<TelemetryHistoryEntry> duplicateHistory = duplicateState.getRecentHistory(MAX_HISTORY_SAMPLES);
            if (!duplicateHistory.isEmpty()) {
                synchronized (canonicalState) {
                    List<TelemetryHistoryEntry> canonicalHistory = new ArrayList<>(canonicalState.history);
                    Set<Instant> existingTimestamps = new HashSet<>();
                    Instant earliestCanonical = null;
                    for (TelemetryHistoryEntry entry : canonicalHistory) {
                        if (entry.getTimestamp() != null) {
                            existingTimestamps.add(entry.getTimestamp());
                            if (earliestCanonical == null || entry.getTimestamp().isBefore(earliestCanonical)) {
                                earliestCanonical = entry.getTimestamp();
                            }
                        }
                    }

                    List<TelemetryHistoryEntry> merged = new ArrayList<>(canonicalHistory);
                    for (TelemetryHistoryEntry entry : duplicateHistory) {
                        Instant ts = entry.getTimestamp();
                        if (ts != null && !existingTimestamps.contains(ts)
                                && (earliestCanonical == null || !ts.isAfter(earliestCanonical))) {
                            merged.add(entry);
                            existingTimestamps.add(ts);
                            preservedSamples++;
                        }
                    }
                    if (preservedSamples > 0) {
                        merged.sort(Comparator.comparing(
                                TelemetryHistoryEntry::getTimestamp,
                                Comparator.nullsLast(Comparator.naturalOrder())));
                        canonicalState.history.clear();
                        int startIdx = Math.max(0, merged.size() - MAX_HISTORY_SAMPLES);
                        for (int i = startIdx; i < merged.size(); i++) {
                            canonicalState.history.addLast(merged.get(i));
                        }
                    }
                }
            }
        }

        deviceRegistry.remove(dupId, duplicateState);
        if (dupId.equals(primaryMacDeviceId)) {
            primaryMacDeviceId = null;
        }

        String message = canonicalId != null
                ? "Superseded duplicate device " + dupId + " into " + canonicalId
                        + " (" + preservedSamples + " history sample(s) preserved)"
                : "Removed confirmed duplicate device " + dupId + " from active registry";
        log.info(message);

        return new DeviceRegistrationResponse(
                dupId,
                duplicateSnapshot.getDeviceName(),
                duplicateSnapshot.getPlatform(),
                duplicateSnapshot.getDeviceType(),
                duplicateSnapshot.getOsVersion(),
                duplicateSnapshot.getIpAddress(),
                false,
                duplicateSnapshot.getTimestamp(),
                duplicateSnapshot.getLastSeen(),
                message);
    }

    private TelemetryRecord ingestLiveTelemetry(TelemetryRecord record, boolean recordHistory) {
        Instant now = clock.instant();
        TelemetryRecord copy = copyRecord(record);
        if (copy.getConnected() == null) {
            copy.setConnected(copy.getDeviceStatus() != DeviceStatus.OFFLINE);
        }
        copy.setLastSeen(now);
        copy.setStale(Boolean.FALSE);

        DeviceState state = deviceRegistry.compute(copy.getDeviceId(), (id, existing) -> {
            DeviceState target = existing != null ? existing : new DeviceState(id, now);
            target.recordTelemetry(copy, now, recordHistory);
            return target;
        });

        return state.toEffectiveSnapshot(now, multiDeviceProperties.getOfflineTimeoutMs());
    }

    private DeviceState resolvePrimaryHistoryDevice() {
        String primaryId = primaryMacDeviceId;
        if (primaryId != null) {
            DeviceState primary = deviceRegistry.get(primaryId);
            if (primary != null) {
                return primary;
            }
        }
        return deviceRegistry.values().stream()
                .filter(state -> state.platform() == DevicePlatform.MACOS && !state.isBrowserSession())
                .findFirst()
                .or(() -> deviceRegistry.values().stream()
                        .filter(state -> state.platform() == DevicePlatform.MACOS)
                        .findFirst())
                .or(() -> deviceRegistry.values().stream().findFirst())
                .orElse(null);
    }

    private void validateHistoryLimit(int limit) {
        if (limit < 1 || limit > MAX_HISTORY_SAMPLES) {
            throw new IllegalArgumentException(
                    "History limit must be between 1 and " + MAX_HISTORY_SAMPLES);
        }
    }

    private void validateLiveRecords(List<TelemetryRecord> records) {
        List<String> errors = new ArrayList<>();
        for (int index = 0; index < records.size(); index++) {
            TelemetryRecord record = records.get(index);
            if (record == null) {
                errors.add("Record[" + index + "]: must not be null");
                continue;
            }
            validateLiveRecordMetadataAndBounds(index, record, errors);
        }
        if (!errors.isEmpty()) {
            throw new TelemetryIngestionException(
                    "Live telemetry validation failed with " + errors.size() + " error(s): "
                            + String.join("; ", errors),
                    errors);
        }
    }

    private List<TelemetryRecord> parseAndValidate(JsonReader reader) {
        List<TelemetryRecord> parsedRecords;
        try {
            parsedRecords = reader.read();
        } catch (JacksonException ex) {
            throw new TelemetryIngestionException("Invalid telemetry JSON format: " + ex.getOriginalMessage(), ex);
        }

        if (parsedRecords == null || parsedRecords.isEmpty()) {
            throw new TelemetryIngestionException("Telemetry JSON must contain at least one record");
        }

        validateRecords(parsedRecords);
        return List.copyOf(parsedRecords);
    }

    private void validateRecords(List<TelemetryRecord> records) {
        List<String> errors = new ArrayList<>();

        for (int index = 0; index < records.size(); index++) {
            validateSingleRecord(index, records.get(index), errors);
        }

        if (!errors.isEmpty()) {
            throw new TelemetryIngestionException(
                    "Telemetry validation failed with " + errors.size() + " error(s): " + String.join("; ", errors),
                    errors);
        }
    }

    private void validateSingleRecord(int index, TelemetryRecord record, List<String> errors) {
        if (record == null) {
            errors.add("Record[" + index + "]: must not be null");
            return;
        }

        Set<ConstraintViolation<TelemetryRecord>> violations = validator.validate(record);
        violations.stream()
                .sorted(Comparator.comparing(v -> v.getPropertyPath().toString()))
                .map(v -> "Record[" + index + "]." + v.getPropertyPath() + ": " + v.getMessage())
                .forEach(errors::add);
    }

    private void validateLiveRecordMetadataAndBounds(int index, TelemetryRecord record, List<String> errors) {
        String[] requiredProperties = {"deviceId", "deviceName", "ipAddress", "timestamp", "deviceStatus"};
        for (String property : requiredProperties) {
            validator.validateProperty(record, property).stream()
                    .map(v -> "Record[" + index + "]." + v.getPropertyPath() + ": " + v.getMessage())
                    .forEach(errors::add);
        }
        String[] optionalNumericProperties = {
                "cpuUsage", "memoryUsage", "networkBandwidth",
                "uploadBandwidthMbps", "downloadBandwidthMbps", "packetLoss",
                "batteryLevel", "backendLatencyMs", "devicePixelRatio",
                "downlinkMbps", "rttMs", "batteryChargingTimeSeconds",
                "batteryDischargingTimeSeconds", "downlinkMaxMbps",
                "deviceMemoryGb", "probeDownloadMbps", "probeUploadMbps"
        };
        for (String property : optionalNumericProperties) {
            validateOptionalNumericProperty(index, record, property, errors);
        }
    }

    private void validateOptionalNumericProperty(
            int index,
            TelemetryRecord record,
            String property,
            List<String> errors) {
        validator.validateProperty(record, property).stream()
                .filter(v -> v.getInvalidValue() != null)
                .map(v -> "Record[" + index + "]." + v.getPropertyPath() + ": " + v.getMessage())
                .forEach(errors::add);
    }

    private static String normalizeOptionalText(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim();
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

    private static boolean isBrowserTelemetry(
            DevicePlatform platform,
            String deviceType,
            String networkInterface,
            String browserName) {
        if (platform == DevicePlatform.IOS
                || platform == DevicePlatform.IPADOS
                || platform == DevicePlatform.ANDROID) {
            return true;
        }
        if (browserName != null && !browserName.isBlank()) {
            return true;
        }
        if ("DESKTOP_BROWSER".equalsIgnoreCase(deviceType) || "BROWSER".equalsIgnoreCase(deviceType)) {
            return true;
        }
        return "SAFARI_WEB".equalsIgnoreCase(networkInterface)
                || "CHROME_WEB".equalsIgnoreCase(networkInterface)
                || "FIREFOX_WEB".equalsIgnoreCase(networkInterface)
                || "EDGE_WEB".equalsIgnoreCase(networkInterface)
                || "BROWSER_WEB".equalsIgnoreCase(networkInterface);
    }

    private static TelemetryRecord copyRecord(TelemetryRecord source) {
        TelemetryRecord copy = new TelemetryRecord(
                source.getDeviceId(),
                source.getDeviceName(),
                source.getIpAddress(),
                source.getTimestamp(),
                source.getCpuUsage(),
                source.getMemoryUsage(),
                source.getNetworkBandwidth(),
                source.getPacketLoss(),
                source.getDeviceStatus());
        copy.setUploadBandwidthMbps(source.getUploadBandwidthMbps());
        copy.setDownloadBandwidthMbps(source.getDownloadBandwidthMbps());
        copy.setPlatform(source.getPlatform());
        copy.setDeviceType(source.getDeviceType());
        copy.setOsVersion(source.getOsVersion());
        copy.setNetworkInterface(source.getNetworkInterface());
        copy.setBatteryLevel(source.getBatteryLevel());
        copy.setCharging(source.getCharging());
        copy.setNetworkConnectivity(source.getNetworkConnectivity());
        copy.setBackendLatencyMs(source.getBackendLatencyMs());
        copy.setLastSeen(source.getLastSeen());
        copy.setConnected(source.getConnected());
        copy.setStale(source.getStale());
        copy.setConnectionState(source.getConnectionState());
        copy.setBrowserName(source.getBrowserName());
        copy.setBrowserVersion(source.getBrowserVersion());
        copy.setUserAgent(source.getUserAgent());
        copy.setLanguage(source.getLanguage());
        copy.setLanguages(source.getLanguages());
        copy.setTimezone(source.getTimezone());
        copy.setScreenWidth(source.getScreenWidth());
        copy.setScreenHeight(source.getScreenHeight());
        copy.setAvailableScreenWidth(source.getAvailableScreenWidth());
        copy.setAvailableScreenHeight(source.getAvailableScreenHeight());
        copy.setViewportWidth(source.getViewportWidth());
        copy.setViewportHeight(source.getViewportHeight());
        copy.setDevicePixelRatio(source.getDevicePixelRatio());
        copy.setScreenOrientation(source.getScreenOrientation());
        copy.setMaxTouchPoints(source.getMaxTouchPoints());
        copy.setPageVisible(source.getPageVisible());
        copy.setBrowserOnline(source.getBrowserOnline());
        copy.setSessionUptimeSeconds(source.getSessionUptimeSeconds());
        copy.setSuccessfulRequests(source.getSuccessfulRequests());
        copy.setFailedRequests(source.getFailedRequests());
        copy.setLastSuccessfulHeartbeat(source.getLastSuccessfulHeartbeat());
        copy.setConnectionType(source.getConnectionType());
        copy.setEffectiveConnectionType(source.getEffectiveConnectionType());
        copy.setDownlinkMbps(source.getDownlinkMbps());
        copy.setRttMs(source.getRttMs());
        copy.setBatteryReason(source.getBatteryReason());
        copy.setConnectionApiSupported(source.getConnectionApiSupported());
        copy.setBatteryApiSupported(source.getBatteryApiSupported());
        copy.setWakeLockSupported(source.getWakeLockSupported());
        copy.setWakeLockActive(source.getWakeLockActive());
        copy.setSecureContext(source.getSecureContext());
        copy.setBatteryChargingTimeSeconds(source.getBatteryChargingTimeSeconds());
        copy.setBatteryDischargingTimeSeconds(source.getBatteryDischargingTimeSeconds());
        copy.setDownlinkMaxMbps(source.getDownlinkMaxMbps());
        copy.setSaveData(source.getSaveData());
        copy.setDeviceMemoryGb(source.getDeviceMemoryGb());
        copy.setHardwareConcurrency(source.getHardwareConcurrency());
        copy.setProbeDownloadMbps(source.getProbeDownloadMbps());
        copy.setProbeUploadMbps(source.getProbeUploadMbps());
        copy.setProbeMeasuredAt(source.getProbeMeasuredAt());
        copy.setConnectionReason(source.getConnectionReason());
        return copy;
    }

    @FunctionalInterface
    private interface JsonReader {
        List<TelemetryRecord> read();
    }

    /**
     * Per-device thread-safe state container holding registration metadata, latest snapshot,
     * and an independent bounded 60-sample rolling history.
     */
    private static final class DeviceState {

        private final String deviceId;
        private final Instant registeredAt;
        private final Deque<TelemetryHistoryEntry> history = new ArrayDeque<>(MAX_HISTORY_SAMPLES);

        private String deviceName;
        private DevicePlatform platform;
        private String deviceType;
        private String osVersion;
        private String ipAddress;
        private String networkInterface;
        private Instant lastSeen;
        private boolean disconnected;
        private TelemetryRecord latestSnapshot;

        DeviceState(String deviceId, Instant registeredAt) {
            this.deviceId = deviceId;
            this.registeredAt = registeredAt;
            this.lastSeen = registeredAt;
        }

        synchronized void register(
                String deviceName,
                DevicePlatform platform,
                String deviceType,
                String osVersion,
                String ipAddress,
                String networkInterface,
                Instant now) {
            this.deviceName = deviceName;
            this.platform = platform;
            this.deviceType = deviceType;
            this.osVersion = osVersion;
            this.ipAddress = ipAddress;
            this.networkInterface = networkInterface;
            this.lastSeen = now;
            this.disconnected = false;

            if (this.latestSnapshot == null) {
                TelemetryRecord placeholder = new TelemetryRecord(
                        deviceId,
                        deviceName,
                        ipAddress,
                        now,
                        null,
                        null,
                        null,
                        null,
                        DeviceStatus.ONLINE);
                placeholder.setPlatform(platform);
                placeholder.setDeviceType(deviceType);
                placeholder.setOsVersion(osVersion);
                placeholder.setNetworkInterface(networkInterface);
                placeholder.setLastSeen(now);
                placeholder.setConnected(Boolean.TRUE);
                placeholder.setStale(Boolean.FALSE);
                this.latestSnapshot = placeholder;
            } else {
                this.disconnected = false;
                this.latestSnapshot.setDeviceName(deviceName);
                this.latestSnapshot.setPlatform(platform);
                this.latestSnapshot.setDeviceType(deviceType);
                if (osVersion != null) {
                    this.latestSnapshot.setOsVersion(osVersion);
                }
                if (ipAddress != null) {
                    this.latestSnapshot.setIpAddress(ipAddress);
                }
                if (networkInterface != null) {
                    this.latestSnapshot.setNetworkInterface(networkInterface);
                }
                this.latestSnapshot.setTimestamp(now);
                this.latestSnapshot.setLastSeen(now);
                this.latestSnapshot.setLastSuccessfulHeartbeat(now);
                this.latestSnapshot.setConnectionState("CONNECTED");
                if (isBrowserTelemetry(platform, deviceType, networkInterface, this.latestSnapshot.getBrowserName())) {
                    this.latestSnapshot.setPageVisible(Boolean.TRUE);
                }
                this.latestSnapshot.setConnected(Boolean.TRUE);
                this.latestSnapshot.setStale(Boolean.FALSE);
                if (this.latestSnapshot.getDeviceStatus() == DeviceStatus.OFFLINE) {
                    this.latestSnapshot.setDeviceStatus(DeviceStatus.ONLINE);
                }
            }
        }

        synchronized void disconnect(Instant now) {
            this.disconnected = true;
            this.lastSeen = now;
            if (this.latestSnapshot != null) {
                this.latestSnapshot = buildOfflineSnapshot(this.latestSnapshot, now, "DISCONNECTED");
            }
        }

        synchronized void clearLatestSnapshot() {
            this.latestSnapshot = null;
        }

        synchronized void recordTelemetry(TelemetryRecord record, Instant now, boolean recordHistory) {
            this.deviceName = record.getDeviceName();
            if (record.getPlatform() != null) {
                this.platform = record.getPlatform();
            }
            if (record.getDeviceType() != null) {
                this.deviceType = record.getDeviceType();
            }
            if (record.getOsVersion() != null) {
                this.osVersion = record.getOsVersion();
            }
            this.ipAddress = record.getIpAddress();
            if (record.getNetworkInterface() != null) {
                this.networkInterface = record.getNetworkInterface();
            }
            this.lastSeen = now;
            this.disconnected = false;
            this.latestSnapshot = record;

            if (recordHistory) {
                TelemetryHistoryEntry entry = TelemetryHistoryEntry.fromRecord(record);
                if (history.size() >= MAX_HISTORY_SAMPLES) {
                    history.removeFirst();
                }
                history.addLast(entry);
            }
        }

        synchronized TelemetryRecord toEffectiveSnapshot(Instant now, long offlineTimeoutMs) {
            if (latestSnapshot == null) {
                return null;
            }
            boolean timedOut = lastSeen != null && lastSeen.plusMillis(offlineTimeoutMs).isBefore(now);
            if (disconnected || timedOut) {
                String stateLabel = disconnected
                        ? "DISCONNECTED"
                        : (isBrowserTelemetry(
                                latestSnapshot.getPlatform(),
                                latestSnapshot.getDeviceType(),
                                latestSnapshot.getNetworkInterface(),
                                latestSnapshot.getBrowserName())
                                ? "STALE_BACKGROUNDED"
                                : "STALE");
                return buildOfflineSnapshot(latestSnapshot, lastSeen, stateLabel);
            }
            TelemetryRecord copy = copyRecord(latestSnapshot);
            copy.setLastSeen(lastSeen);
            boolean activeConn = copy.getDeviceStatus() != DeviceStatus.OFFLINE;
            copy.setConnected(activeConn);
            copy.setStale(Boolean.FALSE);
            if (!activeConn) {
                copy.setConnectionState("OFFLINE");
            } else if (Boolean.FALSE.equals(copy.getPageVisible())) {
                copy.setConnectionState("BACKGROUNDED");
            } else {
                copy.setConnectionState("CONNECTED");
            }
            return copy;
        }

        synchronized List<TelemetryHistoryEntry> getRecentHistory(int limit) {
            int size = history.size();
            if (size == 0) {
                return List.of();
            }
            int skip = Math.max(0, size - limit);
            List<TelemetryHistoryEntry> result = new ArrayList<>(Math.min(size, limit));
            int index = 0;
            for (TelemetryHistoryEntry entry : history) {
                if (index >= skip) {
                    result.add(entry);
                }
                index++;
            }
            return List.copyOf(result);
        }

        synchronized String deviceId() {
            return deviceId;
        }

        synchronized String deviceName() {
            return deviceName;
        }

        synchronized DevicePlatform platform() {
            return platform;
        }

        synchronized boolean isBrowserSession() {
            String browserName = latestSnapshot != null ? latestSnapshot.getBrowserName() : null;
            return isBrowserTelemetry(platform, deviceType, networkInterface, browserName);
        }

        synchronized String deviceType() {
            return deviceType;
        }

        synchronized String osVersion() {
            return osVersion;
        }

        synchronized String ipAddress() {
            return ipAddress;
        }

        synchronized Instant registeredAt() {
            return registeredAt;
        }

        synchronized Instant lastSeen() {
            return lastSeen;
        }

        private TelemetryRecord buildOfflineSnapshot(TelemetryRecord base, Instant seenAt, String stateLabel) {
            TelemetryRecord offline = new TelemetryRecord(
                    base.getDeviceId(),
                    base.getDeviceName(),
                    base.getIpAddress(),
                    base.getTimestamp(),
                    null,
                    null,
                    null,
                    null,
                    DeviceStatus.OFFLINE);
            offline.setPlatform(base.getPlatform());
            offline.setDeviceType(base.getDeviceType());
            offline.setOsVersion(base.getOsVersion());
            offline.setNetworkInterface(base.getNetworkInterface());
            offline.setNetworkConnectivity(base.getNetworkConnectivity());
            offline.setBrowserName(base.getBrowserName());
            offline.setBrowserVersion(base.getBrowserVersion());
            offline.setUserAgent(base.getUserAgent());
            offline.setLanguage(base.getLanguage());
            offline.setLanguages(base.getLanguages());
            offline.setTimezone(base.getTimezone());
            offline.setScreenWidth(base.getScreenWidth());
            offline.setScreenHeight(base.getScreenHeight());
            offline.setAvailableScreenWidth(base.getAvailableScreenWidth());
            offline.setAvailableScreenHeight(base.getAvailableScreenHeight());
            offline.setViewportWidth(base.getViewportWidth());
            offline.setViewportHeight(base.getViewportHeight());
            offline.setDevicePixelRatio(base.getDevicePixelRatio());
            offline.setScreenOrientation(base.getScreenOrientation());
            offline.setMaxTouchPoints(base.getMaxTouchPoints());
            offline.setConnectionType(base.getConnectionType());
            offline.setEffectiveConnectionType(base.getEffectiveConnectionType());
            offline.setLastSuccessfulHeartbeat(base.getLastSuccessfulHeartbeat() != null ? base.getLastSuccessfulHeartbeat() : seenAt);
            offline.setSuccessfulRequests(base.getSuccessfulRequests());
            offline.setFailedRequests(base.getFailedRequests());
            offline.setBatteryReason(base.getBatteryReason());
            offline.setConnectionApiSupported(base.getConnectionApiSupported());
            offline.setBatteryApiSupported(base.getBatteryApiSupported());
            offline.setWakeLockSupported(base.getWakeLockSupported());
            offline.setWakeLockActive(Boolean.FALSE);
            offline.setLastSeen(seenAt);
            offline.setConnected(Boolean.FALSE);
            offline.setStale(Boolean.TRUE);
            offline.setConnectionState(stateLabel);
            return offline;
        }
    }
}
