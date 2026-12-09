package com.telemetry.networkmonitor.config;

import com.telemetry.networkmonitor.dto.ApiErrorResponse;
import com.telemetry.networkmonitor.service.TelemetryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Protects {@code POST /api/telemetry} so ingestion is allowed only when {@code telemetry.source.mode=ingest}
 * and requests supply a matching {@value #API_KEY_HEADER} header compared in constant time.
 */
@Component
public class IngestApiKeyInterceptor implements HandlerInterceptor {

    public static final String API_KEY_HEADER = "X-API-Key";
    private static final Logger log = LoggerFactory.getLogger(IngestApiKeyInterceptor.class);

    private final TelemetryService telemetryService;
    private final ObjectMapper objectMapper;
    private final String configuredApiKey;

    public IngestApiKeyInterceptor(
            TelemetryService telemetryService,
            ObjectMapper objectMapper,
            @Value("${telemetry.ingest.api-key:}") String configuredApiKey) {
        this.telemetryService = Objects.requireNonNull(telemetryService, "TelemetryService must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");
        this.configuredApiKey = configuredApiKey == null ? "" : configuredApiKey;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        if (!TelemetryService.INGEST_SOURCE_MODE.equalsIgnoreCase(telemetryService.getSourceMode())) {
            writeError(
                    request,
                    response,
                    HttpStatus.NOT_FOUND,
                    "Telemetry ingestion is only available in 'ingest' mode");
            return false;
        }

        if (configuredApiKey.isBlank()) {
            log.warn("Rejected telemetry ingestion on {} because ingest API key is not configured",
                    request.getRequestURI());
            writeError(request, response, HttpStatus.UNAUTHORIZED, "Unauthorized telemetry ingestion request");
            return false;
        }

        String providedApiKey = request.getHeader(API_KEY_HEADER);
        if (providedApiKey == null || providedApiKey.isBlank()) {
            log.warn("Rejected telemetry ingestion on {} due to missing {}",
                    request.getRequestURI(), API_KEY_HEADER);
            writeError(request, response, HttpStatus.UNAUTHORIZED, "Unauthorized telemetry ingestion request");
            return false;
        }

        byte[] expectedBytes = configuredApiKey.getBytes(StandardCharsets.UTF_8);
        byte[] providedBytes = providedApiKey.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expectedBytes, providedBytes)) {
            log.warn("Rejected telemetry ingestion on {} due to invalid {}",
                    request.getRequestURI(), API_KEY_HEADER);
            writeError(request, response, HttpStatus.UNAUTHORIZED, "Unauthorized telemetry ingestion request");
            return false;
        }

        return true;
    }

    private void writeError(
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String message) throws IOException {
        String path = request.getRequestURI() == null ? "" : request.getRequestURI();
        ApiErrorResponse errorBody = new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                path,
                List.of());
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(errorBody));
    }
}
