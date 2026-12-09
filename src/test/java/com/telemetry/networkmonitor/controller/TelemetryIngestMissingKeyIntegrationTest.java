package com.telemetry.networkmonitor.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "telemetry.source.mode=ingest"
})
@AutoConfigureMockMvc
class TelemetryIngestMissingKeyIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void failsClosedWith401WhenServerIngestApiKeyIsNotConfigured() throws Exception {
        String payload = """
                {
                  "deviceId": "SHEETALS-MACBOOK-AIR",
                  "deviceName": "Sheetals-MacBook-Air",
                  "ipAddress": "192.168.1.42",
                  "timestamp": "2026-12-07T12:00:00Z",
                  "cpuUsage": 15.0,
                  "memoryUsage": 50.0,
                  "networkBandwidth": null,
                  "packetLoss": null,
                  "deviceStatus": "ONLINE"
                }
                """;

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", "any-client-key")
                        .content(payload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceMode").value("ingest"))
                .andExpect(jsonPath("$.loadedDevices").value(0));

        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }
}
