package com.telemetry.networkmonitor.controller;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.telemetry.networkmonitor.config.MacBookMonitoringProperties;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.service.MacOsTelemetryCollectorService;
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

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "telemetry.source.mode=macos",
        "telemetry.macbook.collection-interval-ms=600000",
        "telemetry.macbook.device-id=MACBOOK-01",
        "telemetry.security.require-auth=true",
        "telemetry.security.agent-token=demo-shared-secret"
})
@AutoConfigureMockMvc
class MultiDeviceTelemetryIntegrationTest {

    private static final String TOKEN_HEADER = "X-Agent-Token";
    private static final String VALID_TOKEN = "demo-shared-secret";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void enforcesAgentAuthenticationOnIngestionRegistrationAndDisconnect() throws Exception {
        String registerBody = """
                {
                  "deviceId": "UNAUTH-01",
                  "deviceName": "Unauthorized-Phone",
                  "platform": "IOS"
                }
                """;

        mockMvc.perform(post("/api/devices/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/telemetry")
                        .header(TOKEN_HEADER, "wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "UNAUTH-01",
                                  "deviceName": "Unauthorized-Phone",
                                  "platform": "IOS"
                                }
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/devices/MACBOOK-01/disconnect")
                        .header(TOKEN_HEADER, "wrong-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsMalformedOrOutOfRangeTelemetryPayloads() throws Exception {
        mockMvc.perform(post("/api/telemetry")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ bad json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/telemetry")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "bad@id!",
                                  "deviceName": " ",
                                  "platform": "WINDOWS",
                                  "cpuUsage": 140.0,
                                  "batteryLevel": -5.0
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details", hasSize(4)));
    }

    @Test
    void supportsMultipleIndependentDevicesSimultaneousIngestionAlertsHistoriesAndPhoneConnectDisconnect()
            throws Exception {
        // 1. Register MacBook 2, Windows Laptop, iPhone, Android Phone
        registerDevice("MACBOOK-02", "MacBook-Pro-2", "MACOS", "192.168.1.21");
        registerDevice("WINDOWS-01", "Windows-Laptop", "WINDOWS", "192.168.1.31");
        registerDevice("IOS-PHONE-01", "Student-iPhone", "IOS", "192.168.1.41");
        registerDevice("ANDROID-PHONE-02", "Student-Pixel", "ANDROID", "192.168.1.42");

        // 2. Concurrent telemetry ingestion from MacBook 2 and Windows Laptop
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch latch = new CountDownLatch(2);
        pool.submit(() -> {
            try {
                mockMvc.perform(post("/api/telemetry")
                                .header(TOKEN_HEADER, VALID_TOKEN)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "deviceId": "MACBOOK-02",
                                          "deviceName": "MacBook-Pro-2",
                                          "platform": "MACOS",
                                          "ipAddress": "192.168.1.21",
                                          "cpuUsage": 22.0,
                                          "memoryUsage": 45.0,
                                          "uploadBandwidthMbps": 4.5,
                                          "downloadBandwidthMbps": 32.0,
                                          "packetLoss": 0.0,
                                          "deviceStatus": "ONLINE"
                                        }
                                        """))
                        .andExpect(status().isOk());
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                latch.countDown();
            }
        });
        pool.submit(() -> {
            try {
                mockMvc.perform(post("/api/telemetry")
                                .header(TOKEN_HEADER, VALID_TOKEN)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "deviceId": "WINDOWS-01",
                                          "deviceName": "Windows-Laptop",
                                          "platform": "WINDOWS",
                                          "osVersion": "Microsoft Windows 11 Pro",
                                          "ipAddress": "192.168.1.31",
                                          "cpuUsage": 94.5,
                                          "memoryUsage": 61.0,
                                          "uploadBandwidthMbps": 1.2,
                                          "downloadBandwidthMbps": 18.4,
                                          "packetLoss": 0.0,
                                          "deviceStatus": "ONLINE"
                                        }
                                        """))
                        .andExpect(status().isOk());
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                latch.countDown();
            }
        });
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        // 3. Send iPhone Safari telemetry with full browser/screen diagnostics and null OS-restricted metrics
        mockMvc.perform(post("/api/telemetry")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "IOS-PHONE-01",
                                  "deviceName": "Student-iPhone",
                                  "platform": "IOS",
                                  "osVersion": "iOS 18.2",
                                  "browserName": "Safari",
                                  "browserVersion": "18.2",
                                  "userAgent": "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) Safari/604.1",
                                  "language": "en-US",
                                  "languages": ["en-US", "en"],
                                  "timezone": "Asia/Kolkata",
                                  "screenWidth": 393,
                                  "screenHeight": 852,
                                  "availableScreenWidth": 393,
                                  "availableScreenHeight": 852,
                                  "viewportWidth": 393,
                                  "viewportHeight": 659,
                                  "devicePixelRatio": 3.0,
                                  "screenOrientation": "portrait-primary",
                                  "maxTouchPoints": 5,
                                  "pageVisible": true,
                                  "browserOnline": true,
                                  "sessionUptimeSeconds": 42,
                                  "successfulRequests": 5,
                                  "failedRequests": 0,
                                  "lastSuccessfulHeartbeat": "2026-12-10T03:30:00Z",
                                  "connectionType": "UNKNOWN",
                                  "connectionApiSupported": false,
                                  "batteryApiSupported": false,
                                  "wakeLockSupported": false,
                                  "wakeLockActive": false,
                                  "batteryReason": "Battery Status API unsupported in iOS Safari",
                                  "networkInterface": "SAFARI_WEB",
                                  "ipAddress": "192.168.1.41",
                                  "cpuUsage": null,
                                  "memoryUsage": null,
                                  "networkBandwidth": null,
                                  "packetLoss": null,
                                  "batteryLevel": null,
                                  "charging": null,
                                  "networkConnectivity": "UNKNOWN",
                                  "backendLatencyMs": 14.2,
                                  "deviceStatus": "ONLINE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cpuUsage").value(nullValue()))
                .andExpect(jsonPath("$.batteryLevel").doesNotExist())
                .andExpect(jsonPath("$.backendLatencyMs").value(14.2))
                .andExpect(jsonPath("$.browserName").value("Safari"))
                .andExpect(jsonPath("$.screenWidth").value(393))
                .andExpect(jsonPath("$.viewportHeight").value(659))
                .andExpect(jsonPath("$.connectionState").value("CONNECTED"))
                .andExpect(jsonPath("$.batteryReason").value("Battery Status API unsupported in iOS Safari"));

        // 4. Verify all devices exist independently without overwriting each other
        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].deviceId", hasItem("MACBOOK-01")))
                .andExpect(jsonPath("$[*].deviceId", hasItem("MACBOOK-02")))
                .andExpect(jsonPath("$[*].deviceId", hasItem("WINDOWS-01")))
                .andExpect(jsonPath("$[*].deviceId", hasItem("IOS-PHONE-01")))
                .andExpect(jsonPath("$[*].deviceId", hasItem("ANDROID-PHONE-02")));

        // 5. Verify independent histories
        mockMvc.perform(get("/api/devices/MACBOOK-02/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].downloadBandwidthMbps").value(32.0));

        mockMvc.perform(get("/api/devices/IOS-PHONE-01/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].cpuUsage").value(nullValue()))
                .andExpect(jsonPath("$[0].batteryLevel").doesNotExist())
                .andExpect(jsonPath("$[0].backendLatencyMs").value(14.2))
                .andExpect(jsonPath("$[0].sessionUptimeSeconds").value(42))
                .andExpect(jsonPath("$[0].successfulRequests").value(5))
                .andExpect(jsonPath("$[0].pageVisible").value(true))
                .andExpect(jsonPath("$[0].browserOnline").value(true))
                .andExpect(jsonPath("$[0].viewportWidth").value(393));

        // 6. Verify alerts are strictly device-specific (WINDOWS-01 high CPU does not trigger on MACBOOK-02)
        mockMvc.perform(get("/api/alerts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].deviceId").value("WINDOWS-01"))
                .andExpect(jsonPath("$[0].platform").value("WINDOWS"))
                .andExpect(jsonPath("$[0].metric").value("CPU_USAGE"))
                .andExpect(jsonPath("$[0].severity").value("CRITICAL"));

        // 7. Disconnect phone -> marked OFFLINE and stale, history preserved on reconnect
        mockMvc.perform(post("/api/devices/IOS-PHONE-01/disconnect")
                        .header(TOKEN_HEADER, VALID_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.connected").value(false));

        mockMvc.perform(get("/api/devices/IOS-PHONE-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceStatus").value("OFFLINE"))
                .andExpect(jsonPath("$.connected").value(false))
                .andExpect(jsonPath("$.stale").value(true))
                .andExpect(jsonPath("$.connectionState").value("DISCONNECTED"))
                .andExpect(jsonPath("$.batteryLevel").doesNotExist());

        registerDevice("IOS-PHONE-01", "Student-iPhone", "IOS", "192.168.1.41");
        mockMvc.perform(get("/api/devices/IOS-PHONE-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceStatus").value("ONLINE"))
                .andExpect(jsonPath("$.connected").value(true))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.connectionState").value("CONNECTED"));
        mockMvc.perform(get("/api/devices/IOS-PHONE-01/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void supersedeEndpointRequiresAuthRejectsSelfSupersedeAndCleansUpConfirmedDuplicate() throws Exception {
        registerDevice("IPHONE-275096", "My iPhone", "IOS", "192.168.1.8");
        registerDevice("IPHONE-416427", "My iPhone", "IOS", "192.168.1.8");

        mockMvc.perform(post("/api/devices/IPHONE-275096/supersede"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/devices/IPHONE-416427/supersede")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"canonicalDeviceId\":\"IPHONE-416427\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/devices/IPHONE-275096/supersede")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"canonicalDeviceId\":\"IPHONE-416427\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceId").value("IPHONE-275096"))
                .andExpect(jsonPath("$.connected").value(false))
                .andExpect(jsonPath("$.message", containsString("IPHONE-416427")));

        mockMvc.perform(get("/api/devices/IPHONE-275096"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/devices/IPHONE-416427"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.connected").value(true));
    }

    @Test
    void registersAndroidTabletAndIpadAlongsideIphoneWithPlatformSpecificMetadata() throws Exception {
        mockMvc.perform(post("/api/devices/register")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "ANDROID-TABLET-778899",
                                  "deviceName": "Android Tablet",
                                  "platform": "ANDROID",
                                  "deviceType": "TABLET",
                                  "osVersion": "Android 14 (Chrome 131.0)",
                                  "networkInterface": "CHROME_WEB",
                                  "ipAddress": "192.168.1.55"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceId").value("ANDROID-TABLET-778899"))
                .andExpect(jsonPath("$.platform").value("ANDROID"))
                .andExpect(jsonPath("$.deviceType").value("TABLET"));

        mockMvc.perform(post("/api/devices/register")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "IPAD-112233",
                                  "deviceName": "iPad",
                                  "platform": "IPADOS",
                                  "deviceType": "TABLET",
                                  "osVersion": "iPadOS 17.5 (Safari 17.5)",
                                  "networkInterface": "SAFARI_WEB",
                                  "ipAddress": "192.168.1.56"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceId").value("IPAD-112233"))
                .andExpect(jsonPath("$.platform").value("IPADOS"))
                .andExpect(jsonPath("$.deviceType").value("TABLET"));

        mockMvc.perform(post("/api/telemetry")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "ANDROID-TABLET-778899",
                                  "deviceName": "Android Tablet",
                                  "platform": "ANDROID",
                                  "deviceType": "TABLET",
                                  "browserName": "Chrome",
                                  "browserVersion": "131.0",
                                  "networkInterface": "CHROME_WEB",
                                  "backendLatencyMs": 8.4,
                                  "deviceStatus": "ONLINE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.platform").value("ANDROID"))
                .andExpect(jsonPath("$.deviceType").value("TABLET"))
                .andExpect(jsonPath("$.browserName").value("Chrome"))
                .andExpect(jsonPath("$.networkInterface").value("CHROME_WEB"));
    }

    @Test
    void pairingInfoAndQrEndpointsPointDirectlyToMobileSafariPage() throws Exception {
        mockMvc.perform(get("/api/pairing/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baseUrl", containsString("http://")))
                .andExpect(jsonPath("$.mobilePageUrl", endsWith("/mobile.html")))
                .andExpect(jsonPath("$.mobileConnectUrl", containsString("/mobile.html#token=" + VALID_TOKEN)))
                .andExpect(jsonPath("$.agentToken").value(VALID_TOKEN))
                .andExpect(jsonPath("$.authRequired").value(true))
                .andExpect(jsonPath("$.pairingPayloadJson", containsString(VALID_TOKEN)))
                .andExpect(jsonPath("$.qrCodeUrl").value("/api/pairing/qr"));

        byte[] png = mockMvc.perform(get("/api/pairing/qr"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();

        // Decode actual QR PNG to verify iPhone Camera opens the dedicated /mobile.html URL with pairing fragment
        BufferedImage qrImage = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(qrImage).isNotNull();
        String decodedQr = new QRCodeReader()
                .decode(new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(qrImage))))
                .getText();
        assertThat(decodedQr).startsWith("http://").endsWith("/mobile.html#token=" + VALID_TOKEN);
    }

    @Test
    void mobileSafariPageAndStaticAssetsLoadSuccessfully() throws Exception {
        mockMvc.perform(get("/mobile.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Mobile Telemetry Connect")))
                .andExpect(content().string(containsString("CONNECT")))
                .andExpect(content().string(containsString("DISCONNECT")));

        mockMvc.perform(get("/mobile"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/mobile.html"));

        mockMvc.perform(get("/connect"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/mobile.html"));

        mockMvc.perform(get("/css/mobile.css")).andExpect(status().isOk());
        mockMvc.perform(get("/js/mobile.js")).andExpect(status().isOk());
    }

    @Test
    void persistsExtendedAndroidTelemetryAndProtectsControlledNetworkSpeedProbeEndpoints() throws Exception {
        registerDevice("ANDROID-TAB-EXT", "Galaxy Tab", "ANDROID", "192.168.1.58");

        mockMvc.perform(post("/api/telemetry")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "ANDROID-TAB-EXT",
                                  "deviceName": "Galaxy Tab",
                                  "platform": "ANDROID",
                                  "deviceType": "TABLET",
                                  "browserName": "Chrome",
                                  "browserVersion": "131.0",
                                  "networkInterface": "CHROME_WEB",
                                  "secureContext": true,
                                  "batteryApiSupported": true,
                                  "batteryLevel": 82.5,
                                  "charging": false,
                                  "batteryDischargingTimeSeconds": 5400.0,
                                  "connectionApiSupported": true,
                                  "connectionType": "WIFI",
                                  "effectiveConnectionType": "4G",
                                  "downlinkMbps": 38.0,
                                  "downlinkMaxMbps": 150.0,
                                  "rttMs": 20.0,
                                  "saveData": false,
                                  "deviceMemoryGb": 8.0,
                                  "hardwareConcurrency": 8,
                                  "probeDownloadMbps": 95.4,
                                  "probeUploadMbps": 62.1,
                                  "probeMeasuredAt": "2026-12-10T05:30:00Z",
                                  "backendLatencyMs": 9.2,
                                  "deviceStatus": "ONLINE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secureContext").value(true))
                .andExpect(jsonPath("$.batteryLevel").value(82.5))
                .andExpect(jsonPath("$.batteryDischargingTimeSeconds").value(5400.0))
                .andExpect(jsonPath("$.downlinkMaxMbps").value(150.0))
                .andExpect(jsonPath("$.saveData").value(false))
                .andExpect(jsonPath("$.deviceMemoryGb").value(8.0))
                .andExpect(jsonPath("$.hardwareConcurrency").value(8))
                .andExpect(jsonPath("$.probeDownloadMbps").value(95.4))
                .andExpect(jsonPath("$.probeUploadMbps").value(62.1))
                .andExpect(jsonPath("$.cpuUsage").doesNotExist())
                .andExpect(jsonPath("$.downloadBandwidthMbps").doesNotExist());

        mockMvc.perform(get("/api/devices/ANDROID-TAB-EXT/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].secureContext").value(true))
                .andExpect(jsonPath("$[0].downlinkMaxMbps").value(150.0))
                .andExpect(jsonPath("$[0].deviceMemoryGb").value(8.0))
                .andExpect(jsonPath("$[0].hardwareConcurrency").value(8))
                .andExpect(jsonPath("$[0].probeDownloadMbps").value(95.4))
                .andExpect(jsonPath("$[0].probeUploadMbps").value(62.1));

        // Controlled speed probe endpoints require valid agent token
        mockMvc.perform(get("/api/network-test/download?bytes=4096"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/network-test/upload")
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content(new byte[2048]))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/network-test/download?bytes=4096")
                        .header(TOKEN_HEADER, VALID_TOKEN))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/network-test/upload")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content(new byte[2048]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receivedBytes").value(2048));
    }

    private void registerDevice(String id, String name, String platform, String ip) throws Exception {
        mockMvc.perform(post("/api/devices/register")
                        .header(TOKEN_HEADER, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "%s",
                                  "deviceName": "%s",
                                  "platform": "%s",
                                  "ipAddress": "%s"
                                }
                                """.formatted(id, name, platform, ip)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceId").value(id))
                .andExpect(jsonPath("$.connected").value(true));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class DeterministicMacCollectorConfig {
        @Bean
        @Primary
        MacOsTelemetryCollectorService deterministicCollector(MacBookMonitoringProperties props) {
            SystemCommandExecutor noop = cmd -> new SystemCommandExecutor.CommandResult(false, 1, "");
            return new MacOsTelemetryCollectorService(
                    props,
                    noop,
                    () -> 0.25,
                    System::nanoTime,
                    () -> "MacBook-1.local",
                    Clock.systemUTC()) {
                @Override
                public synchronized TelemetryRecord collectSnapshot() {
                    TelemetryRecord r = new TelemetryRecord(
                            "MACBOOK-01",
                            "MacBook-1",
                            "192.168.1.10",
                            Instant.parse("2026-12-09T11:00:00Z"),
                            25.0,
                            45.0,
                            12.0,
                            0.0,
                            DeviceStatus.ONLINE);
                    r.setUploadBandwidthMbps(2.0);
                    r.setDownloadBandwidthMbps(10.0);
                    return r;
                }
            };
        }
    }
}
