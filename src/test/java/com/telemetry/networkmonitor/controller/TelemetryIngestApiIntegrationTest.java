package com.telemetry.networkmonitor.controller;

import com.telemetry.networkmonitor.config.TelemetryPayloadSizeFilter;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "telemetry.source.mode=ingest",
        "telemetry.ingest.api-key=secret-ingest-key-123"
})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class TelemetryIngestApiIntegrationTest {

    private static final String CONFIGURED_KEY = "secret-ingest-key-123";
    private static final String WRONG_KEY = "wrong-provided-key-999";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void rejectsMissingBlankAndIncorrectApiKeyWith401WithoutLeakingKeys(CapturedOutput output) throws Exception {
        String validPayload = validPayloadJson("SHEETALS-MACBOOK-AIR", "Sheetals-MacBook-Air");

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(content().string(not(containsString(CONFIGURED_KEY))));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", "   ")
                        .content(validPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(content().string(not(containsString(CONFIGURED_KEY))));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", WRONG_KEY)
                        .content(validPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(content().string(not(containsString(CONFIGURED_KEY))))
                .andExpect(content().string(not(containsString(WRONG_KEY))));

        assertThat(output.getAll()).doesNotContain(CONFIGURED_KEY);
        assertThat(output.getAll()).doesNotContain(WRONG_KEY);

        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void rejectsMalformedEmptyArrayAndInvalidFieldPayloadsWithSafe400Responses() throws Exception {
        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content("{ malformed-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Malformed telemetry JSON payload"))
                .andExpect(content().string(not(containsString(CONFIGURED_KEY))));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content("null"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content("[" + validPayloadJson("SHEETALS-MACBOOK-AIR", "Sheetals-MacBook-Air") + "]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Malformed telemetry JSON payload"));

        // Invalid deviceId length (>64), format, deviceName (>128), and metric bounds
        String tooLongId = "A".repeat(65);
        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(validPayloadJson(tooLongId, "Sheetals-MacBook-Air")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details", hasItem(containsString("64 characters"))));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(validPayloadJson("bad@device id!", "Sheetals-MacBook-Air")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details", hasItem(containsString("1-64 characters"))));

        String tooLongName = "N".repeat(129);
        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(validPayloadJson("SHEETALS-MACBOOK-AIR", tooLongName)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details", hasItem(containsString("128 characters"))));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content("""
                                {
                                  "deviceId": "",
                                  "deviceName": "Sheetals-MacBook-Air",
                                  "ipAddress": "999.999.1.1",
                                  "timestamp": "2026-12-07T12:00:00Z",
                                  "cpuUsage": 150.0,
                                  "memoryUsage": -5.0,
                                  "networkBandwidth": -1.0,
                                  "packetLoss": 0.0,
                                  "deviceStatus": "ONLINE"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details", hasItem(containsString("Device ID"))))
                .andExpect(jsonPath("$.details", hasItem(containsString("IP address"))))
                .andExpect(jsonPath("$.details", hasItem(containsString("CPU usage"))))
                .andExpect(content().string(not(containsString(CONFIGURED_KEY))));

        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void enforcesSixteenKilobyteLimitForContentLengthAndChunkedRequestsWithoutFullBuffering() throws Exception {
        String basePayload = validPayloadJson("SHEETALS-MACBOOK-AIR", "Sheetals-MacBook-Air");
        byte[] baseBytes = basePayload.getBytes(StandardCharsets.UTF_8);

        // Exactly 16 KB (16,384 bytes) valid JSON -> accepted
        int exactPadding = TelemetryPayloadSizeFilter.MAX_INGEST_PAYLOAD_BYTES - baseBytes.length;
        byte[] exactLimitPayload = (basePayload + " ".repeat(exactPadding)).getBytes(StandardCharsets.UTF_8);
        assertThat(exactLimitPayload.length).isEqualTo(TelemetryPayloadSizeFilter.MAX_INGEST_PAYLOAD_BYTES);

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(exactLimitPayload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        // 16 KB + 1 byte (Content-Length present) -> 413 Payload Too Large
        byte[] overLimitPayload = (basePayload + " ".repeat(exactPadding + 1)).getBytes(StandardCharsets.UTF_8);
        assertThat(overLimitPayload.length).isEqualTo(TelemetryPayloadSizeFilter.MAX_INGEST_PAYLOAD_BYTES + 1);

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(overLimitPayload))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(content().string(not(containsString(CONFIGURED_KEY))));

        // Chunked oversized 128 KB stream (Content-Length == -1) -> 413 without reading entire stream
        String largeChunkedJson = "{\"deviceId\":\"SHEETALS-MACBOOK-AIR\",\"deviceName\":\""
                + "X".repeat(128 * 1024)
                + "\"}";
        byte[] largeChunkedBytes = largeChunkedJson.getBytes(StandardCharsets.UTF_8);
        AtomicLong bytesConsumed = new AtomicLong();

        mockMvc.perform(post("/api/telemetry")
                        .with(chunkedRequestWithStream(largeChunkedBytes, bytesConsumed, true)))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(content().string(not(containsString(CONFIGURED_KEY))));

        assertThat(bytesConsumed.get())
                .isLessThanOrEqualTo(TelemetryPayloadSizeFilter.MAX_INGEST_PAYLOAD_BYTES + 1L);

        // Matrix parameter path (/api/telemetry;v=1) cannot bypass Content-Length or chunked size limit
        mockMvc.perform(post("/api/telemetry;v=1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(overLimitPayload))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.status").value(413));

        AtomicLong matrixChunkedBytes = new AtomicLong();
        mockMvc.perform(post("/api/telemetry;v=1")
                        .with(chunkedRequestWithStream(largeChunkedBytes, matrixChunkedBytes, true)))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.status").value(413));
        assertThat(matrixChunkedBytes.get())
                .isLessThanOrEqualTo(TelemetryPayloadSizeFilter.MAX_INGEST_PAYLOAD_BYTES + 1L);

        // Query parameters do not bypass the size limit
        mockMvc.perform(post("/api/telemetry?debug=true")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(overLimitPayload))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.status").value(413));

        // Ambiguous raw paths (duplicate slashes / dot segments, as sent by curl --path-as-is) are rejected safely
        mockMvc.perform(post("/api/telemetry")
                        .with(rawRequestUri("/api//telemetry"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(overLimitPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/telemetry")
                        .with(rawRequestUri("/api/./telemetry"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(overLimitPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Unauthenticated oversized chunked request returns 401 and consumes zero body bytes
        AtomicLong unauthBytesConsumed = new AtomicLong();
        mockMvc.perform(post("/api/telemetry")
                        .with(chunkedRequestWithStream(largeChunkedBytes, unauthBytesConsumed, false)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        assertThat(unauthBytesConsumed.get()).isZero();
    }

    @Test
    void rejectsUnsupportedMethodsWith405AndUnsupportedContentTypeWith415Safely() throws Exception {
        mockMvc.perform(get("/api/telemetry"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.message").value("HTTP method not allowed for this endpoint"));

        mockMvc.perform(put("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(validPayloadJson("SHEETALS-MACBOOK-AIR", "Sheetals-MacBook-Air")))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.TEXT_PLAIN)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content("plain text telemetry"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.message").value("Unsupported Content-Type; expected application/json"))
                .andExpect(content().string(not(containsString(CONFIGURED_KEY))));
    }

    @Test
    void ingestsValidPayloadsWithNullableMetricsAndKeepsGetEndpointsPublic(CapturedOutput output) throws Exception {
        String firstSample = """
                {
                  "deviceId": "SHEETALS-MACBOOK-AIR",
                  "deviceName": "Sheetals-MacBook-Air",
                  "ipAddress": "192.168.1.42",
                  "timestamp": "2026-12-07T12:00:00Z",
                  "cpuUsage": 19.5,
                  "memoryUsage": 82.0,
                  "networkBandwidth": null,
                  "uploadBandwidthMbps": null,
                  "downloadBandwidthMbps": null,
                  "packetLoss": null,
                  "deviceStatus": "ONLINE"
                }
                """;

        String secondSample = """
                {
                  "deviceId": "SHEETALS-MACBOOK-AIR",
                  "deviceName": "Sheetals-MacBook-Air",
                  "ipAddress": "192.168.1.42",
                  "timestamp": "2026-12-07T12:00:10Z",
                  "cpuUsage": 24.0,
                  "memoryUsage": 80.5,
                  "networkBandwidth": 14.2,
                  "uploadBandwidthMbps": 1.8,
                  "downloadBandwidthMbps": 12.4,
                  "packetLoss": 0.0,
                  "deviceStatus": "ONLINE"
                }
                """;

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(firstSample))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.deviceId").value("SHEETALS-MACBOOK-AIR"))
                .andExpect(content().string(not(containsString(CONFIGURED_KEY))));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", CONFIGURED_KEY)
                        .content(secondSample))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        // Existing GET endpoints remain publicly accessible without X-API-Key
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.sourceMode").value("ingest"))
                .andExpect(jsonPath("$.loadedDevices").value(1))
                .andExpect(jsonPath("$.activeAlerts").value(1));

        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].deviceId").value("SHEETALS-MACBOOK-AIR"))
                .andExpect(jsonPath("$[0].uploadBandwidthMbps").value(1.8))
                .andExpect(jsonPath("$[0].downloadBandwidthMbps").value(12.4));

        mockMvc.perform(get("/api/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].uploadBandwidthMbps").value(nullValue()))
                .andExpect(jsonPath("$[0].downloadBandwidthMbps").value(nullValue()))
                .andExpect(jsonPath("$[0].packetLoss").value(nullValue()))
                .andExpect(jsonPath("$[1].uploadBandwidthMbps").value(1.8))
                .andExpect(jsonPath("$[1].downloadBandwidthMbps").value(12.4))
                .andExpect(jsonPath("$[1].packetLoss").value(0.0));

        mockMvc.perform(get("/api/alerts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].metric").value("MEMORY_USAGE"));

        mockMvc.perform(get("/api/statistics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalDevices").value(1));

        assertThat(output.getAll()).doesNotContain(CONFIGURED_KEY);
    }

    private String validPayloadJson(String deviceId, String deviceName) {
        return """
                {
                  "deviceId": "%s",
                  "deviceName": "%s",
                  "ipAddress": "192.168.1.42",
                  "timestamp": "2026-12-07T12:00:00Z",
                  "cpuUsage": 22.5,
                  "memoryUsage": 64.0,
                  "networkBandwidth": null,
                  "packetLoss": null,
                  "deviceStatus": "ONLINE"
                }
                """.formatted(deviceId, deviceName);
    }

    private RequestPostProcessor rawRequestUri(String rawUri) {
        return request -> {
            request.setRequestURI(rawUri);
            return request;
        };
    }

    private RequestPostProcessor chunkedRequestWithStream(
            byte[] payload,
            AtomicLong bytesConsumed,
            boolean includeValidApiKey) {
        return original -> {
            MockHttpServletRequest chunked = new MockHttpServletRequest(
                    original.getMethod(), original.getRequestURI()) {
                private final ByteArrayInputStream delegate = new ByteArrayInputStream(payload);
                private final ServletInputStream inputStream = new ServletInputStream() {
                    @Override
                    public int read() {
                        int value = delegate.read();
                        if (value != -1) {
                            bytesConsumed.incrementAndGet();
                        }
                        return value;
                    }

                    @Override
                    public int read(byte[] b, int off, int len) {
                        int count = delegate.read(b, off, len);
                        if (count > 0) {
                            bytesConsumed.addAndGet(count);
                        }
                        return count;
                    }

                    @Override
                    public boolean isFinished() {
                        return delegate.available() == 0;
                    }

                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public void setReadListener(ReadListener readListener) {
                    }
                };

                @Override
                public long getContentLengthLong() {
                    return -1L;
                }

                @Override
                public int getContentLength() {
                    return -1;
                }

                @Override
                public ServletInputStream getInputStream() {
                    return inputStream;
                }
            };
            chunked.setContentType(MediaType.APPLICATION_JSON_VALUE);
            if (includeValidApiKey) {
                chunked.addHeader("X-API-Key", CONFIGURED_KEY);
            }
            chunked.addHeader("Transfer-Encoding", "chunked");
            for (String headerName : Collections.list(original.getHeaderNames())) {
                if (!"Content-Length".equalsIgnoreCase(headerName)
                        && !"X-API-Key".equalsIgnoreCase(headerName)) {
                    chunked.addHeader(headerName, original.getHeader(headerName));
                }
            }
            return chunked;
        };
    }
}
