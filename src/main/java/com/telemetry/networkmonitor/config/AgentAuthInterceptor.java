package com.telemetry.networkmonitor.config;

import com.telemetry.networkmonitor.dto.ApiErrorResponse;
import com.telemetry.networkmonitor.service.PairingService;
import com.telemetry.networkmonitor.service.TelemetryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Enforces shared-token authentication on device registration, telemetry ingestion,
 * supersede/disconnect, and network-test endpoints in multi-device modes.
 */
@Component
public class AgentAuthInterceptor implements HandlerInterceptor {

    public static final String AGENT_TOKEN_HEADER = "X-Agent-Token";
    public static final String AUTHORIZATION_HEADER = "Authorization";

    private final PairingService pairingService;
    private final ObjectMapper objectMapper;
    private final TelemetryService telemetryService;

    public AgentAuthInterceptor(PairingService pairingService, ObjectMapper objectMapper) {
        this(pairingService, objectMapper, null);
    }

    @Autowired
    public AgentAuthInterceptor(
            PairingService pairingService,
            ObjectMapper objectMapper,
            TelemetryService telemetryService) {
        this.pairingService = Objects.requireNonNull(pairingService, "PairingService must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");
        this.telemetryService = telemetryService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        if (telemetryService != null
                && TelemetryService.INGEST_SOURCE_MODE.equalsIgnoreCase(telemetryService.getSourceMode())
                && uri != null
                && uri.startsWith("/api/telemetry")) {
            // Render ingest mode delegates /api/telemetry auth to IngestApiKeyInterceptor (X-API-Key).
            return true;
        }
        String agentToken = request.getHeader(AGENT_TOKEN_HEADER);
        String authHeader = request.getHeader(AUTHORIZATION_HEADER);
        if (pairingService.isAuthorized(agentToken, authHeader)) {
            return true;
        }

        ApiErrorResponse body = new ApiErrorResponse(
                Instant.now(),
                HttpStatus.UNAUTHORIZED.value(),
                HttpStatus.UNAUTHORIZED.getReasonPhrase(),
                "Missing or invalid agent authentication token",
                uri == null ? "" : uri,
                List.of("Provide a valid token in the X-Agent-Token header or Authorization: Bearer <token>"));
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(body));
        return false;
    }
}
