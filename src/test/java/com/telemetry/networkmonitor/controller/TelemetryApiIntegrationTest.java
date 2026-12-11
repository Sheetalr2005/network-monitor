package com.telemetry.networkmonitor.controller;

import com.telemetry.networkmonitor.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TelemetryApiIntegrationTest {

    private static final String ISO_INSTANT_REGEX =
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?Z$";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Test
    void getAllDevicesReturnsAllSixSampleDevices() throws Exception {
        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(6)))
                .andExpect(jsonPath("$[0].deviceId").value("DEV-001"))
                .andExpect(jsonPath("$[0].deviceName").value("Core-Router-01"))
                .andExpect(jsonPath("$[0].deviceStatus").value("ONLINE"))
                .andExpect(jsonPath("$[5].deviceId").value("DEV-006"))
                .andExpect(jsonPath("$[5].deviceStatus").value("MAINTENANCE"));
    }

    @Test
    void getDeviceByIdReturnsSingleMatchingDevice() throws Exception {
        mockMvc.perform(get("/api/devices/DEV-001"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.deviceId").value("DEV-001"))
                .andExpect(jsonPath("$.deviceName").value("Core-Router-01"))
                .andExpect(jsonPath("$.ipAddress").value("10.0.0.1"))
                .andExpect(jsonPath("$.timestamp").value("2026-12-05T07:30:00Z"))
                .andExpect(jsonPath("$.cpuUsage").value(42.5))
                .andExpect(jsonPath("$.memoryUsage").value(58.2))
                .andExpect(jsonPath("$.networkBandwidth").value(845.6))
                .andExpect(jsonPath("$.packetLoss").value(0.02))
                .andExpect(jsonPath("$.deviceStatus").value("ONLINE"));
    }

    @Test
    void getDeviceByIdReturns404WhenUnknown() throws Exception {
        mockMvc.perform(get("/api/devices/DEV-999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.timestamp").value(matchesPattern(ISO_INSTANT_REGEX)))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Device not found with ID: DEV-999"))
                .andExpect(jsonPath("$.path").value("/api/devices/DEV-999"))
                .andExpect(jsonPath("$.details", hasSize(0)));
    }

    @Test
    void getDeviceByIdReturns400ForInvalidIds() throws Exception {
        mockMvc.perform(get("/api/devices/{id}", " "))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Invalid request parameter"))
                .andExpect(jsonPath("$.details", hasSize(1)));

        mockMvc.perform(get("/api/devices/{id}", "bad@id"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value("/api/devices/bad@id"))
                .andExpect(jsonPath("$.details[0]", containsString("1-64 characters")));

        mockMvc.perform(get("/api/devices/{id}", "A".repeat(65)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details", hasSize(1)));
    }

    @Test
    void getStatisticsReturnsCalculatedNetworkStatistics() throws Exception {
        mockMvc.perform(get("/api/statistics"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.totalDevices").value(6))
                .andExpect(jsonPath("$.onlineDevices").value(3))
                .andExpect(jsonPath("$.offlineDevices").value(1))
                .andExpect(jsonPath("$.degradedDevices").value(1))
                .andExpect(jsonPath("$.maintenanceDevices").value(1))
                .andExpect(jsonPath("$.averageCpuUsage", closeTo(38.6667, 0.001)))
                .andExpect(jsonPath("$.averageMemoryUsage", closeTo(45.1333, 0.001)))
                .andExpect(jsonPath("$.totalNetworkBandwidth", closeTo(2839.1, 0.001)))
                .andExpect(jsonPath("$.averageNetworkBandwidth", closeTo(473.1833, 0.001)))
                .andExpect(jsonPath("$.averagePacketLoss", closeTo(16.7667, 0.001)))
                .andExpect(jsonPath("$.highestCpuDevice.deviceId").value("DEV-002"))
                .andExpect(jsonPath("$.highestBandwidthDevice.deviceId").value("DEV-003"));
    }

    @Test
    void getAlertsReturnsDetectedSampleAnomalies() throws Exception {
        mockMvc.perform(get("/api/alerts"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].deviceId").value("DEV-002"))
                .andExpect(jsonPath("$[0].deviceName").value("Edge-Firewall-01"))
                .andExpect(jsonPath("$[0].metric").value("CPU_USAGE"))
                .andExpect(jsonPath("$[0].actualValue").value(78.4))
                .andExpect(jsonPath("$[0].threshold").value(75.0))
                .andExpect(jsonPath("$[0].severity").value("WARNING"))
                .andExpect(jsonPath("$[1].deviceId").value("DEV-003"))
                .andExpect(jsonPath("$[1].deviceName").value("Dist-Switch-A1"))
                .andExpect(jsonPath("$[1].metric").value("NETWORK_BANDWIDTH"))
                .andExpect(jsonPath("$[1].actualValue").value(920.0))
                .andExpect(jsonPath("$[1].threshold").value(850.0))
                .andExpect(jsonPath("$[1].severity").value("WARNING"));
    }

    @Test
    void getHealthReturnsUpStatusAndLiveCounts() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.applicationName").value("network-monitor"))
                .andExpect(jsonPath("$.loadedDevices").value(6))
                .andExpect(jsonPath("$.activeAlerts").value(2))
                .andExpect(jsonPath("$.sourceMode").value("sample"))
                .andExpect(jsonPath("$.timestamp").value(matchesPattern(ISO_INSTANT_REGEX)));
    }

    @Test
    void getHistoryReturnsEmptyInSampleModeAndValidatesLimitParameter() throws Exception {
        mockMvc.perform(get("/api/history"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(get("/api/history").param("limit", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details[0]", containsString("at least 1")));

        mockMvc.perform(get("/api/history").param("limit", "61"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details[0]", containsString("not exceed 60")));

        mockMvc.perform(get("/api/history").param("limit", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void dashboardStaticAssetsLoadSuccessfully() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("index.html"));

        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("MacBook Real-Time Telemetry Monitor")));

        mockMvc.perform(get("/css/dashboard.css")).andExpect(status().isOk());
        mockMvc.perform(get("/js/api.js")).andExpect(status().isOk());
        mockMvc.perform(get("/js/charts.js")).andExpect(status().isOk());
        mockMvc.perform(get("/js/tooltips.js")).andExpect(status().isOk());
        mockMvc.perform(get("/js/snapshot.js")).andExpect(status().isOk());
        mockMvc.perform(get("/js/dashboard.js")).andExpect(status().isOk());
    }

    @Test
    void unauthenticatedPostTelemetryIsRejectedInSampleModeAndGetEndpointsRemainAccessible() throws Exception {
        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "MACBOOK-TEST",
                                  "deviceName": "Test-MacBook",
                                  "ipAddress": "192.168.1.10",
                                  "timestamp": "2026-12-07T12:00:00Z",
                                  "cpuUsage": 15.0,
                                  "memoryUsage": 50.0,
                                  "networkBandwidth": 1.0,
                                  "packetLoss": 0.0,
                                  "deviceStatus": "ONLINE"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(6)));
        mockMvc.perform(get("/api/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void unknownEndpointReturns404ApiErrorResponse() throws Exception {
        mockMvc.perform(get("/api/non-existent"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.path").value("/api/non-existent"));
    }

    @Test
    void unexpectedServerErrorReturns500WithoutLeakingInternalDetails() throws Exception {
        MockMvc isolatedMvc = MockMvcBuilders.standaloneSetup(new FailingTestController())
                .setControllerAdvice(globalExceptionHandler)
                .build();

        isolatedMvc.perform(get("/api/test-failure"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.error").value("Internal Server Error"))
                .andExpect(jsonPath("$.message").value("An unexpected internal error occurred"))
                .andExpect(jsonPath("$.path").value("/api/test-failure"))
                .andExpect(jsonPath("$.details", hasSize(0)))
                .andExpect(content().string(not(containsString("sensitive-internal-secret"))));
    }

    @RestController
    private static class FailingTestController {

        @GetMapping("/api/test-failure")
        public String fail() {
            throw new IllegalStateException("sensitive-internal-secret");
        }
    }
}
