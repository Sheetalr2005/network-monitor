package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.exception.TelemetryIngestionException;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import jakarta.annotation.PostConstruct;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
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
    private static final TypeReference<List<TelemetryRecord>> TELEMETRY_LIST_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final AtomicReference<List<TelemetryRecord>> telemetryRecords = new AtomicReference<>(List.of());

    public TelemetryService(ObjectMapper objectMapper, Validator validator) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");
        this.validator = Objects.requireNonNull(validator, "Validator must not be null");
    }

    /**
     * Loads the default sample telemetry dataset when the application starts.
     */
    @PostConstruct
    public void init() {
        loadDefaultTelemetry();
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
     * Returns an unmodifiable snapshot of the currently loaded telemetry records.
     */
    public List<TelemetryRecord> getLoadedRecords() {
        return telemetryRecords.get();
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

    private void replaceRecords(List<TelemetryRecord> records) {
        telemetryRecords.set(records);
    }

    @FunctionalInterface
    private interface JsonReader {
        List<TelemetryRecord> read() throws JacksonException;
    }
}
