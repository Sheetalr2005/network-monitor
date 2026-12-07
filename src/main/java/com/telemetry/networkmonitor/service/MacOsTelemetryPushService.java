package com.telemetry.networkmonitor.service;

import jakarta.annotation.PreDestroy;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pushes locally collected MacBook {@link TelemetryRecord} snapshots to a configured remote
 * {@code ingest} endpoint over HTTPS (or localhost HTTP for local testing) using {@link HttpClient}.
 */
@Service
public class MacOsTelemetryPushService {

    public static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
    static final int MAX_CONCURRENT_PUSHES = 1;
    static final int MAX_QUEUED_PUSHES = 1;
    static final String API_KEY_HEADER = "X-API-Key";

    private static final Logger log = LoggerFactory.getLogger(MacOsTelemetryPushService.class);

    private final TelemetryService telemetryService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final ThreadPoolExecutor pushExecutor;
    private final boolean pushEnabled;
    private final String pushUrl;
    private final String apiKey;
    private final Duration requestTimeout;

    @Autowired
    public MacOsTelemetryPushService(
            TelemetryService telemetryService,
            ObjectMapper objectMapper,
            @Value("${telemetry.push.enabled:false}") boolean pushEnabled,
            @Value("${telemetry.push.url:}") String pushUrl,
            @Value("${telemetry.ingest.api-key:}") String apiKey) {
        this(
                telemetryService,
                objectMapper,
                HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build(),
                pushEnabled,
                pushUrl,
                apiKey,
                REQUEST_TIMEOUT);
    }

    MacOsTelemetryPushService(
            TelemetryService telemetryService,
            ObjectMapper objectMapper,
            HttpClient httpClient,
            boolean pushEnabled,
            String pushUrl,
            String apiKey,
            Duration requestTimeout) {
        this.telemetryService = Objects.requireNonNull(telemetryService, "TelemetryService must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "HttpClient must not be null");
        this.pushExecutor = createPushExecutor();
        this.pushEnabled = pushEnabled;
        this.pushUrl = pushUrl == null ? "" : pushUrl.trim();
        this.apiKey = apiKey == null ? "" : apiKey;
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "Request timeout must not be null");
    }

    public boolean isPushActive() {
        return pushEnabled
                && TelemetryService.MACOS_SOURCE_MODE.equalsIgnoreCase(telemetryService.getSourceMode());
    }

    /**
     * Submits a MacBook telemetry snapshot to the bounded background push executor without blocking
     * local telemetry collection or the 10-second scheduler. At most one push may be active and at
     * most one push may be queued; excess snapshots are safely skipped.
     *
     * @param record collected local MacBook snapshot
     * @return {@code true} if queued for background delivery, {@code false} if inactive, invalid, or skipped
     */
    public boolean pushSampleAsync(TelemetryRecord record) {
        if (record == null || !isPushActive()) {
            return false;
        }
        if (resolveValidatedDestination() == null) {
            return false;
        }
        try {
            pushExecutor.execute(() -> pushSample(record));
            return true;
        } catch (RejectedExecutionException ex) {
            if (pushExecutor.isShutdown()) {
                log.debug("Skipping MacBook telemetry push because push executor is shutting down");
            } else {
                log.warn("Skipping MacBook telemetry push because the push queue is full");
            }
            return false;
        }
    }

    /**
     * Pushes a collected MacBook telemetry snapshot synchronously when running in {@code macos} mode
     * with push explicitly enabled. Any configuration, network, HTTP error, or timeout failure is logged
     * safely without throwing or exposing secrets so local telemetry collection is never interrupted.
     *
     * @param record collected local MacBook snapshot
     * @return {@code true} if the remote server accepted the sample (2xx), {@code false} otherwise
     */
    public boolean pushSample(TelemetryRecord record) {
        if (record == null || !isPushActive()) {
            return false;
        }

        URI targetUri = resolveValidatedDestination();
        if (targetUri == null) {
            return false;
        }

        final String jsonPayload;
        try {
            jsonPayload = objectMapper.writeValueAsString(record);
        } catch (JacksonException ex) {
            log.warn("Failed to serialize MacBook telemetry snapshot for remote push: {}", ex.getOriginalMessage());
            return false;
        }

        HttpRequest request = HttpRequest.newBuilder(targetUri)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header(API_KEY_HEADER, apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                log.debug("Pushed MacBook telemetry snapshot for {} (HTTP {})", record.getDeviceId(), status);
                return true;
            }
            log.warn("Remote telemetry endpoint rejected snapshot with HTTP {}", status);
            return false;
        } catch (HttpTimeoutException ex) {
            log.warn("Timed out pushing MacBook telemetry snapshot after {} ms", requestTimeout.toMillis());
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted while pushing MacBook telemetry snapshot");
            return false;
        } catch (IOException ex) {
            log.warn("Unable to reach remote telemetry endpoint ({})", ex.getClass().getSimpleName());
            return false;
        } catch (RuntimeException ex) {
            log.warn("Unexpected error pushing MacBook telemetry snapshot ({})", ex.getClass().getSimpleName());
            return false;
        }
    }

    static URI parseAndValidateDestination(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return null;
        }
        final URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException ex) {
            log.warn("Ignoring invalid telemetry.push.url");
            return null;
        }

        if (!uri.isAbsolute() || uri.getHost() == null || uri.getHost().isBlank() || uri.getUserInfo() != null) {
            log.warn("Ignoring telemetry.push.url without a valid host");
            return null;
        }

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ("https".equals(scheme)) {
            return uri;
        }
        if ("http".equals(scheme) && isLocalhost(uri.getHost())) {
            return uri;
        }

        log.warn("Refusing non-HTTPS telemetry.push.url for non-localhost destination");
        return null;
    }

    @PreDestroy
    public void shutdown() {
        pushExecutor.shutdown();
        try {
            if (!pushExecutor.awaitTermination(500, TimeUnit.MILLISECONDS)) {
                pushExecutor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            pushExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    int getQueuedPushCount() {
        return pushExecutor.getQueue().size();
    }

    boolean isExecutorShutdown() {
        return pushExecutor.isShutdown();
    }

    private URI resolveValidatedDestination() {
        if (pushUrl.isBlank()) {
            log.warn("Skipping MacBook telemetry push because telemetry.push.url is not configured");
            return null;
        }
        if (apiKey.isBlank()) {
            log.warn("Skipping MacBook telemetry push because telemetry.ingest.api-key is not configured");
            return null;
        }
        return parseAndValidateDestination(pushUrl);
    }

    private static ThreadPoolExecutor createPushExecutor() {
        AtomicInteger threadCounter = new AtomicInteger(1);
        ThreadFactory threadFactory = runnable -> {
            Thread thread = new Thread(runnable, "telemetry-push-" + threadCounter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        return new ThreadPoolExecutor(
                MAX_CONCURRENT_PUSHES,
                MAX_CONCURRENT_PUSHES,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(MAX_QUEUED_PUSHES),
                threadFactory,
                new ThreadPoolExecutor.AbortPolicy());
    }

    private static boolean isLocalhost(String host) {
        String normalized = host.toLowerCase(Locale.ROOT);
        return "localhost".equals(normalized)
                || "127.0.0.1".equals(normalized)
                || "::1".equals(normalized)
                || "[::1]".equals(normalized);
    }
}
