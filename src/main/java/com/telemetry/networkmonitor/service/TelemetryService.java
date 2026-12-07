package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.dto.TelemetryHistoryEntry;
import com.telemetry.networkmonitor.dto.TelemetryIngestRequest;
import com.telemetry.networkmonitor.exception.TelemetryIngestionException;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.annotation.PostConstruct;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Service responsible for loading, parsing, and validating network telemetry JSON data.
 */
@Service
public class TelemetryService {

    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);

    public static final String DEFAULT_SAMPLE_RESOURCE = "data/sample-telemetry.json";
    public static final String SAMPLE_SOURCE_MODE = "sample";
    public static final String MACOS_SOURCE_MODE = "macos";
    public static final String INGEST_SOURCE_MODE = "ingest";
    public static final int MAX_HISTORY_SAMPLES = 60;
    public static final Duration INGEST_STALE_TIMEOUT = Duration.ofSeconds(45);
    private static final TypeReference<List<TelemetryRecord>> TELEMETRY_LIST_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final String sourceMode;
    private final Clock clock;
    private final AtomicReference<SnapshotState> snapshotState = new AtomicReference<>(SnapshotState.EMPTY);
    private final Deque<TelemetryHistoryEntry> telemetryHistory = new ArrayDeque<>(MAX_HISTORY_SAMPLES);
    private final Object historyLock = new Object();

    public TelemetryService(ObjectMapper objectMapper, Validator validator) {
        this(objectMapper, validator, SAMPLE_SOURCE_MODE, Clock.systemUTC());
    }

    @Autowired
    public TelemetryService(
            ObjectMapper objectMapper,
            Validator validator,
            @Value("${telemetry.source.mode:sample}") String sourceMode) {
        this(objectMapper, validator, sourceMode, Clock.systemUTC());
    }

    TelemetryService(
            ObjectMapper objectMapper,
            Validator validator,
            String sourceMode,
            Clock clock) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");
        this.validator = Objects.requireNonNull(validator, "Validator must not be null");
        this.sourceMode = normalizeAndValidateSourceMode(sourceMode);
        this.clock = Objects.requireNonNull(clock, "Clock must not be null");
    }

    private String normalizeAndValidateSourceMode(String rawSourceMode) {
        if (rawSourceMode == null || rawSourceMode.isBlank()) {
            throw new IllegalStateException(
                    "telemetry.source.mode must not be blank; expected 'sample', 'macos', or 'ingest'");
        }
        String normalized = rawSourceMode.trim().toLowerCase(java.util.Locale.ROOT);
        if (!SAMPLE_SOURCE_MODE.equals(normalized)
                && !MACOS_SOURCE_MODE.equals(normalized)
                && !INGEST_SOURCE_MODE.equals(normalized)) {
            throw new IllegalStateException(
                    "Invalid telemetry.source.mode '" + rawSourceMode
                            + "'; expected 'sample', 'macos', or 'ingest'");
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
     *
     * @return immutable snapshot of the loaded telemetry records
     */
    public List<TelemetryRecord> loadDefaultTelemetry() {
        return loadFromClasspath(DEFAULT_SAMPLE_RESOURCE);
    }

    /**
     * Loads, parses, and validates telemetry records from a classpath JSON resource.
     *
     * @param resourcePath classpath-relative path to the JSON file
     * @return immutable snapshot of the loaded telemetry records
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
            replaceRecords(records);
            log.info("Loaded {} telemetry records from {}", records.size(), resourcePath);
            return records;
        } catch (IOException ex) {
            throw new TelemetryIngestionException("Failed to read telemetry resource: " + resourcePath, ex);
        }
    }

    /**
     * Parses and validates telemetry records from a raw JSON string without mutating stored state.
     *
     * @param json JSON array string representing telemetry records
     * @return immutable list of validated telemetry records
     */
    public List<TelemetryRecord> parseAndValidateJson(String json) {
        if (json == null || json.isBlank()) {
            throw new TelemetryIngestionException("Telemetry JSON content must not be blank");
        }

        return parseAndValidate(() -> objectMapper.readValue(json, TELEMETRY_LIST_TYPE));
    }

    /**
     * Returns the validated telemetry source mode ({@code sample}, {@code macos}, or {@code ingest}).
     */
    public String getSourceMode() {
        return sourceMode;
    }

    /**
     * Returns an unmodifiable snapshot of the currently loaded telemetry records.
     * In {@code ingest} mode, expires the active snapshot if no sample has arrived within
     * {@link #INGEST_STALE_TIMEOUT} while preserving rolling history.
     */
    public List<TelemetryRecord> getLoadedRecords() {
        clearStaleIngestSnapshotIfExpired();
        return snapshotState.get().records();
    }

    /**
     * Atomically replaces the active in-memory telemetry snapshot with validated live records.
     * Used by real-time host collectors where optional metrics may be {@code null} when unavailable.
     *
     * @param records non-null list of live telemetry records
     */
    public void updateLiveRecords(List<TelemetryRecord> records) {
        Objects.requireNonNull(records, "Telemetry records must not be null");
        validateLiveRecords(records);
        replaceRecords(List.copyOf(records));
    }

    /**
     * Validates an external ingestion request DTO, converts it to a {@link TelemetryRecord}, and
     * records it as the active MacBook snapshot and history entry.
     *
     * @param request incoming telemetry ingestion request payload
     * @return recorded {@link TelemetryRecord}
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
     * Validates a live MacBook telemetry sample, updates the active snapshot, and appends the
     * sample to the rolling {@value #MAX_HISTORY_SAMPLES}-sample history when running in {@code macos}
     * or {@code ingest} mode.
     *
     * @param sample live MacBook telemetry snapshot
     */
    public void recordMacBookSample(TelemetryRecord sample) {
        Objects.requireNonNull(sample, "Telemetry sample must not be null");
        validateLiveRecords(List.of(sample));

        List<TelemetryRecord> snapshot = List.of(sample);
        if (!MACOS_SOURCE_MODE.equalsIgnoreCase(sourceMode)
                && !INGEST_SOURCE_MODE.equalsIgnoreCase(sourceMode)) {
            replaceRecords(snapshot);
            return;
        }

        TelemetryHistoryEntry entry = TelemetryHistoryEntry.fromRecord(sample);
        synchronized (historyLock) {
            replaceRecords(snapshot);
            if (telemetryHistory.size() >= MAX_HISTORY_SAMPLES) {
                telemetryHistory.removeFirst();
            }
            telemetryHistory.addLast(entry);
        }
    }

    /**
     * In {@code ingest} mode, clears the active snapshot if the most recent telemetry sample is at
     * least {@link #INGEST_STALE_TIMEOUT} old, using atomic compare-and-set so a newly received
     * sample is never overwritten by a concurrent stale check. Historical samples are preserved.
     *
     * @return {@code true} if an expired active snapshot was cleared
     */
    public boolean clearStaleIngestSnapshotIfExpired() {
        if (!INGEST_SOURCE_MODE.equalsIgnoreCase(sourceMode)) {
            return false;
        }
        SnapshotState current = snapshotState.get();
        if (current.records().isEmpty() || current.receivedAt() == null) {
            return false;
        }
        Duration elapsed = Duration.between(current.receivedAt(), clock.instant());
        if (elapsed.compareTo(INGEST_STALE_TIMEOUT) < 0) {
            return false;
        }
        boolean cleared = snapshotState.compareAndSet(current, SnapshotState.EMPTY);
        if (cleared) {
            log.warn("Cleared stale ingested telemetry after {} seconds without a new sample",
                    elapsed.toSeconds());
        }
        return cleared;
    }

    Instant getLastIngestReceivedAt() {
        return snapshotState.get().receivedAt();
    }

    /**
     * Returns up to {@code limit} most recent MacBook telemetry history entries in chronological order
     * (oldest to newest).
     *
     * @param limit requested maximum number of samples (must be between 1 and {@value #MAX_HISTORY_SAMPLES})
     * @return immutable chronological list of history entries
     */
    public List<TelemetryHistoryEntry> getRecentHistory(int limit) {
        if (limit < 1 || limit > MAX_HISTORY_SAMPLES) {
            throw new IllegalArgumentException(
                    "History limit must be between 1 and " + MAX_HISTORY_SAMPLES);
        }

        synchronized (historyLock) {
            int size = telemetryHistory.size();
            if (size == 0) {
                return List.of();
            }
            int skip = Math.max(0, size - limit);
            List<TelemetryHistoryEntry> result = new ArrayList<>(Math.min(size, limit));
            int index = 0;
            for (TelemetryHistoryEntry entry : telemetryHistory) {
                if (index >= skip) {
                    result.add(entry);
                }
                index++;
            }
            return List.copyOf(result);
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
                "uploadBandwidthMbps", "downloadBandwidthMbps", "packetLoss"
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

    private void replaceRecords(List<TelemetryRecord> records) {
        if (records.isEmpty()) {
            snapshotState.set(SnapshotState.EMPTY);
        } else {
            snapshotState.set(new SnapshotState(records, clock.instant()));
        }
    }

    private record SnapshotState(List<TelemetryRecord> records, Instant receivedAt) {
        static final SnapshotState EMPTY = new SnapshotState(List.of(), null);
    }

    @FunctionalInterface
    private interface JsonReader {
        List<TelemetryRecord> read() throws JacksonException;
    }
}
