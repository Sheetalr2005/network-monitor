package com.telemetry.networkmonitor.controller;

import com.telemetry.networkmonitor.service.MacOsTelemetryScheduler;
import com.telemetry.networkmonitor.service.SystemCommandExecutor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "telemetry.source.mode=macos",
        "telemetry.macbook.interface-name=en0",
        "telemetry.macbook.collection-interval-ms=600000",
        "telemetry.macbook.device-id=TEST-MACBOOK-IT"
})
@AutoConfigureMockMvc
class MacOsLiveModeIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MacOsTelemetryScheduler scheduler;

    @Autowired
    private StubCommandState stubState;

    @Test
    void liveMacosEndpointsExposeHistoryWithExplicitNullsAlertsDevicesAndHealthUsingStubExecutor() throws Exception {
        assertThat(stubState.commandCalls.get()).isGreaterThan(0);

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.loadedDevices").value(1))
                .andExpect(jsonPath("$.activeAlerts").value(1))
                .andExpect(jsonPath("$.sourceMode").value("macos"));

        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].deviceId").value("TEST-MACBOOK-IT"))
                .andExpect(jsonPath("$[0].ipAddress").value("192.168.1.50"))
                .andExpect(jsonPath("$[0].deviceStatus").value("ONLINE"))
                .andExpect(jsonPath("$[0].memoryUsage", closeTo(85.0, 0.01)))
                .andExpect(jsonPath("$[0].networkBandwidth").value(nullValue()))
                .andExpect(jsonPath("$[0].packetLoss").value(nullValue()));

        mockMvc.perform(get("/api/alerts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].deviceId").value("TEST-MACBOOK-IT"))
                .andExpect(jsonPath("$[0].metric").value("MEMORY_USAGE"))
                .andExpect(jsonPath("$[0].severity").value("WARNING"));

        mockMvc.perform(get("/api/history"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].timestamp").value(notNullValue()))
                .andExpect(jsonPath("$[0].memoryUsage", closeTo(85.0, 0.01)))
                .andExpect(jsonPath("$[0].uploadBandwidthMbps").value(nullValue()))
                .andExpect(jsonPath("$[0].downloadBandwidthMbps").value(nullValue()))
                .andExpect(jsonPath("$[0].packetLoss").value(nullValue()))
                .andExpect(jsonPath("$[0].deviceStatus").value("ONLINE"));

        // Simulate a subsequent 10s sample with traffic delta and available ping packet loss
        stubState.ibytes.addAndGet(12_500_000L);
        stubState.obytes.addAndGet(2_500_000L);
        stubState.pingAvailable.set(true);
        scheduler.pollMacBookTelemetry();

        mockMvc.perform(get("/api/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].uploadBandwidthMbps").value(nullValue()))
                .andExpect(jsonPath("$[0].downloadBandwidthMbps").value(nullValue()))
                .andExpect(jsonPath("$[0].packetLoss").value(nullValue()))
                .andExpect(jsonPath("$[1].uploadBandwidthMbps", greaterThan(0.0)))
                .andExpect(jsonPath("$[1].downloadBandwidthMbps", greaterThan(0.0)))
                .andExpect(jsonPath("$[1].packetLoss").value(0.0))
                .andExpect(jsonPath("$[1].deviceStatus").value("ONLINE"));

        mockMvc.perform(get("/api/history").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].packetLoss").value(0.0))
                .andExpect(jsonPath("$[0].uploadBandwidthMbps", greaterThan(0.0)));
    }

    @Test
    void postTelemetryIsRejectedInMacosModeWithoutAffectingLiveMacBookData() throws Exception {
        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", "any-key")
                        .content("""
                                {
                                  "deviceId": "FAKE-REMOTE",
                                  "deviceName": "Fake-Remote",
                                  "ipAddress": "10.0.0.99",
                                  "timestamp": "2026-12-07T12:00:00Z",
                                  "cpuUsage": 99.0,
                                  "memoryUsage": 99.0,
                                  "networkBandwidth": 100.0,
                                  "packetLoss": 0.0,
                                  "deviceStatus": "ONLINE"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].deviceId").value("TEST-MACBOOK-IT"));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class StubMacOsExecutorConfig {

        @Bean
        StubCommandState stubCommandState() {
            return new StubCommandState();
        }

        @Bean
        @Primary
        SystemCommandExecutor stubMacOsSystemCommandExecutor(StubCommandState state) {
            return new SystemCommandExecutor() {
                @Override
                public CommandResult execute(List<String> command) {
                    return execute(command, DEFAULT_TIMEOUT_MS);
                }

                @Override
                public CommandResult execute(List<String> command, long timeoutMs) {
                    state.commandCalls.incrementAndGet();
                    return switch (command.get(0)) {
                        case "sysctl" -> new CommandResult(true, 0, "8589934592\n");
                        // (200000 + 180000 + 65629) * 16384 / 8589934592 = 85.0%
                        case "vm_stat" -> new CommandResult(true, 0, """
                                Mach Virtual Memory Statistics: (page size of 16384 bytes)
                                Pages active: 200000.
                                Pages wired down: 180000.
                                Pages occupied by compressor: 65629.
                                """);
                        case "ifconfig" -> new CommandResult(true, 0, """
                                en0: flags=8863<UP,BROADCAST,SMART,RUNNING,SIMPLEX,MULTICAST> mtu 1500
                                \tinet 192.168.1.50 netmask 0xffffff00 broadcast 192.168.1.255
                                \tstatus: active
                                """);
                        case "netstat" -> new CommandResult(true, 0, String.format("""
                                Name       Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                                en0        1500  <Link#11>   2e:d7:38:d5:a4:ba 1000     0 %d 500     0 %d     0
                                """, state.ibytes.get(), state.obytes.get()));
                        case "ping" -> state.pingAvailable.get()
                                ? new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n")
                                : new CommandResult(false, 2, "ping: sendto: Operation not permitted\n");
                        case "hostname" -> new CommandResult(true, 0, "Stub-MacBook.local\n");
                        default -> new CommandResult(false, 1, "");
                    };
                }
            };
        }
    }

    static class StubCommandState {
        final AtomicInteger commandCalls = new AtomicInteger();
        final AtomicLong ibytes = new AtomicLong(100_000_000L);
        final AtomicLong obytes = new AtomicLong(50_000_000L);
        final AtomicBoolean pingAvailable = new AtomicBoolean(false);
    }
}
