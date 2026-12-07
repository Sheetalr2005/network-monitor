package com.telemetry.networkmonitor.config;

import com.telemetry.networkmonitor.dto.ApiErrorResponse;
import com.telemetry.networkmonitor.exception.PayloadTooLargeException;
import com.telemetry.networkmonitor.service.TelemetryService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Enforces a hard {@value #MAX_INGEST_PAYLOAD_BYTES}-byte (16 KB) request body limit on
 * {@code POST /api/telemetry} in {@code ingest} mode for both {@code Content-Length} and chunked
 * requests before oversized payloads can be buffered or deserialized.
 */
@Component
public class TelemetryPayloadSizeFilter extends OncePerRequestFilter {

    public static final int MAX_INGEST_PAYLOAD_BYTES = 16 * 1024;
    private static final String PAYLOAD_TOO_LARGE_MESSAGE =
            "Telemetry payload exceeds maximum allowed size of " + MAX_INGEST_PAYLOAD_BYTES + " bytes";
    private static final PathPattern TELEMETRY_PATH_PATTERN =
            PathPatternParser.defaultInstance.parse("/api/telemetry");
    private static final PathPattern TELEMETRY_SUBPATH_PATTERN =
            PathPatternParser.defaultInstance.parse("/api/telemetry/**");

    private final TelemetryService telemetryService;
    private final ObjectMapper objectMapper;

    public TelemetryPayloadSizeFilter(TelemetryService telemetryService, ObjectMapper objectMapper) {
        this.telemetryService = Objects.requireNonNull(telemetryService, "TelemetryService must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!"POST".equalsIgnoreCase(request.getMethod())
                || !TelemetryService.INGEST_SOURCE_MODE.equalsIgnoreCase(telemetryService.getSourceMode())) {
            filterChain.doFilter(request, response);
            return;
        }

        String rawUri = request.getRequestURI();
        if (isAmbiguousPath(rawUri)) {
            writeErrorResponse(request, response, HttpStatus.BAD_REQUEST, "Ambiguous request path");
            return;
        }

        final PathContainer pathWithinApp;
        try {
            RequestPath parsedPath = ServletRequestPathUtils.parseAndCache(request);
            pathWithinApp = parsedPath.pathWithinApplication();
        } catch (RuntimeException ex) {
            writeErrorResponse(request, response, HttpStatus.BAD_REQUEST, "Invalid request path");
            return;
        }

        if (!TELEMETRY_PATH_PATTERN.matches(pathWithinApp)
                && !TELEMETRY_SUBPATH_PATTERN.matches(pathWithinApp)) {
            filterChain.doFilter(request, response);
            return;
        }

        long declaredContentLength = request.getContentLengthLong();
        if (declaredContentLength > MAX_INGEST_PAYLOAD_BYTES) {
            writeErrorResponse(request, response, HttpStatus.CONTENT_TOO_LARGE, PAYLOAD_TOO_LARGE_MESSAGE);
            return;
        }

        BoundedBodyRequestWrapper boundedRequest = new BoundedBodyRequestWrapper(request, MAX_INGEST_PAYLOAD_BYTES);
        try {
            filterChain.doFilter(boundedRequest, response);
        } catch (PayloadTooLargeException ex) {
            if (!response.isCommitted()) {
                writeErrorResponse(request, response, HttpStatus.CONTENT_TOO_LARGE, PAYLOAD_TOO_LARGE_MESSAGE);
            }
        }
    }

    private boolean isAmbiguousPath(String rawUri) {
        if (rawUri == null || rawUri.isEmpty()) {
            return true;
        }
        String lower = rawUri.toLowerCase(Locale.ROOT);
        return lower.contains("//")
                || lower.contains("\\")
                || lower.contains("/./")
                || lower.contains("/../")
                || lower.endsWith("/.")
                || lower.endsWith("/..")
                || lower.contains("%2f")
                || lower.contains("%5c")
                || lower.contains("%2e")
                || lower.contains("%3b");
    }

    private void writeErrorResponse(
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

    private static final class BoundedBodyRequestWrapper extends HttpServletRequestWrapper {

        private final int maxBytes;
        private ServletInputStream boundedStream;
        private BufferedReader reader;

        private BoundedBodyRequestWrapper(HttpServletRequest request, int maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (boundedStream == null) {
                boundedStream = new BoundedServletInputStream(super.getInputStream(), maxBytes);
            }
            return boundedStream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            if (reader == null) {
                String encoding = getCharacterEncoding();
                Charset charset = (encoding != null && !encoding.isBlank())
                        ? Charset.forName(encoding)
                        : StandardCharsets.UTF_8;
                reader = new BufferedReader(new InputStreamReader(getInputStream(), charset));
            }
            return reader;
        }
    }

    private static final class BoundedServletInputStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private final int maxBytes;
        private long bytesRead;

        private BoundedServletInputStream(ServletInputStream delegate, int maxBytes) {
            this.delegate = delegate;
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int value = delegate.read();
            if (value != -1) {
                recordBytesRead(1);
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            long remainingWithSentinel = (maxBytes - bytesRead) + 1L;
            int maxToRead = (int) Math.min(len, Math.max(1L, remainingWithSentinel));
            int count = delegate.read(b, off, maxToRead);
            if (count > 0) {
                recordBytesRead(count);
            }
            return count;
        }

        @Override
        public long skip(long n) throws IOException {
            if (n <= 0) {
                return 0L;
            }
            long maxToSkip = Math.min(n, Math.max(1L, (maxBytes - bytesRead) + 1L));
            long skipped = delegate.skip(maxToSkip);
            if (skipped > 0) {
                recordBytesRead(skipped);
            }
            return skipped;
        }

        private void recordBytesRead(long count) {
            bytesRead += count;
            if (bytesRead > maxBytes) {
                throw new PayloadTooLargeException(PAYLOAD_TOO_LARGE_MESSAGE);
            }
        }

        @Override
        public boolean isFinished() {
            return delegate.isFinished();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            delegate.setReadListener(readListener);
        }
    }
}
