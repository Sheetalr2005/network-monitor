package com.telemetry.networkmonitor.service;

import com.sun.net.httpserver.HttpServer;
import com.telemetry.networkmonitor.config.MacBookMonitoringProperties;
import com.telemetry.networkmonitor.dto.TelemetryIngestRequest;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.service.SystemCommandExecutor.CommandResult;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class MacOsTelemetryPushServiceTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-07T12:30:00Z");
    private static final String TEST_API_KEY = "push-secret-test-key-456";

    private static ValidatorFactory validatorFactory;
    private static Validator validator;
    private static JsonMapper jsonMapper;

    @BeforeAll
    static void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
        jsonMapper = JsonMapper.builder().build();
    }

    @AfterAll
    static void tearDown() {
        if (validatorFactory != null) {
            validatorFactory.close();
        }
    }

    @Test
    void pushIsDisabledByDefaultInMacosConfiguration() throws Exception {
        AtomicInteger requestsReceived = new AtomicInteger();
        HttpServer server = startServer(exchange -> {
            requestsReceived.incrementAndGet();
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
        });
        try {
            String localUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/telemetry";
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(
                            JacksonAutoConfiguration.class,
                            ValidationAutoConfiguration.class))
                    .withBean(TelemetryService.class, () -> new TelemetryService(jsonMapper, validator, "macos"))
                    .withBean(MacOsTelemetryPushService.class)
                    .withPropertyValues(
                            "telemetry.source.mode=macos",
                            "telemetry.push.url=" + localUrl,
                            "telemetry.ingest.api-key=" + TEST_API_KEY)
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        MacOsTelemetryPushService pushService = context.getBean(MacOsTelemetryPushService.class);
                        assertThat(pushService.isPushActive()).isFalse();
                        assertThat(pushService.pushSample(sampleRecord(null, null, null))).isFalse();
                    });
            assertThat(requestsReceived.get()).isZero();
            assertThat(MacOsTelemetryPushService.REQUEST_TIMEOUT).isEqualTo(Duration.ofSeconds(5));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void pushesValidJsonPayloadAndApiKeyHeaderToLocalHttpServerWithoutLoggingSecret(CapturedOutput output)
            throws Exception {
        AtomicReference<String> receivedMethod = new AtomicReference<>();
        AtomicReference<String> receivedContentType = new AtomicReference<>();
        AtomicReference<String> receivedApiKey = new AtomicReference<>();
        AtomicReference<String> receivedBody = new AtomicReference<>();

        HttpServer server = startServer(exchange -> {
            receivedMethod.set(exchange.getRequestMethod());
            receivedContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            receivedApiKey.set(exchange.getRequestHeaders().getFirst("X-API-Key"));
            receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = "{\"status\":\"ACCEPTED\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(202, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });

        try {
            String localUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/telemetry";
            TelemetryService telemetryService = new TelemetryService(jsonMapper, validator, "macos");
            MacOsTelemetryPushService pushService = new MacOsTelemetryPushService(
                    telemetryService, jsonMapper, true, localUrl, TEST_API_KEY);

            TelemetryRecord sample = sampleRecord(1.5, 11.2, null);
            assertThat(pushService.isPushActive()).isTrue();
            assertThat(pushService.pushSample(sample)).isTrue();

            assertThat(receivedMethod.get()).isEqualTo("POST");
            assertThat(receivedContentType.get()).isEqualTo("application/json");
            assertThat(receivedApiKey.get()).isEqualTo(TEST_API_KEY);

            TelemetryIngestRequest parsed = jsonMapper.readValue(receivedBody.get(), TelemetryIngestRequest.class);
            assertThat(validator.validate(parsed)).isEmpty();
            assertThat(parsed.getDeviceId()).isEqualTo("SHEETALS-MACBOOK-AIR");
            assertThat(parsed.getDeviceName()).isEqualTo("Sheetals-MacBook-Air");
            assertThat(parsed.getIpAddress()).isEqualTo("192.168.1.42");
            assertThat(parsed.getTimestamp()).isEqualTo(FIXED_TIME);
            assertThat(parsed.getCpuUsage()).isEqualTo(27.5);
            assertThat(parsed.getMemoryUsage()).isEqualTo(64.2);
            assertThat(parsed.getUploadBandwidthMbps()).isEqualTo(1.5);
            assertThat(parsed.getDownloadBandwidthMbps()).isEqualTo(11.2);
            assertThat(parsed.getPacketLoss()).isNull();
            assertThat(parsed.getDeviceStatus()).isEqualTo(DeviceStatus.ONLINE);
            assertThat(output.getAll()).doesNotContain(TEST_API_KEY);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void doesNotPushInSampleOrIngestModeEvenWhenEnabled() throws Exception {
        AtomicInteger requestsReceived = new AtomicInteger();
        HttpServer server = startServer(exchange -> {
            requestsReceived.incrementAndGet();
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
        });

        try {
            String localUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/telemetry";
            TelemetryService sampleService = new TelemetryService(jsonMapper, validator, "sample");
            MacOsTelemetryPushService samplePush = new MacOsTelemetryPushService(
                    sampleService, jsonMapper, true, localUrl, TEST_API_KEY);
            assertThat(samplePush.isPushActive()).isFalse();
            assertThat(samplePush.pushSample(sampleRecord(1.0, 2.0, 0.0))).isFalse();

            TelemetryService ingestService = new TelemetryService(jsonMapper, validator, "ingest");
            MacOsTelemetryPushService ingestPush = new MacOsTelemetryPushService(
                    ingestService, jsonMapper, true, localUrl, TEST_API_KEY);
            assertThat(ingestPush.isPushActive()).isFalse();
            assertThat(ingestPush.pushSample(sampleRecord(1.0, 2.0, 0.0))).isFalse();

            assertThat(requestsReceived.get()).isZero();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void missingUrlOrKeyFailsSafelyWithoutThrowingOrSendingRequests(CapturedOutput output) throws Exception {
        AtomicInteger requestsReceived = new AtomicInteger();
        HttpServer server = startServer(exchange -> {
            requestsReceived.incrementAndGet();
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
        });

        try {
            String localUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/telemetry";
            TelemetryService telemetryService = new TelemetryService(jsonMapper, validator, "macos");
            TelemetryRecord record = sampleRecord(null, null, 0.0);

            MacOsTelemetryPushService missingUrl = new MacOsTelemetryPushService(
                    telemetryService, jsonMapper, true, "  ", TEST_API_KEY);
            assertThat(missingUrl.pushSample(record)).isFalse();

            MacOsTelemetryPushService missingKey = new MacOsTelemetryPushService(
                    telemetryService, jsonMapper, true, localUrl, "");
            assertThat(missingKey.pushSample(record)).isFalse();

            MacOsTelemetryPushService blankKey = new MacOsTelemetryPushService(
                    telemetryService, jsonMapper, true, localUrl, "   ");
            assertThat(blankKey.pushSample(record)).isFalse();

            assertThat(requestsReceived.get()).isZero();
            assertThat(output.getAll()).doesNotContain(TEST_API_KEY);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsNonHttpsRemoteUrlsAndAllowsHttpsRemoteAndLocalhostHttp() {
        TelemetryService telemetryService = new TelemetryService(jsonMapper, validator, "macos");

        assertThat(MacOsTelemetryPushService.parseAndValidateDestination(
                "https://network-monitor.onrender.com/api/telemetry")).isNotNull();
        assertThat(MacOsTelemetryPushService.parseAndValidateDestination(
                "http://localhost:8080/api/telemetry")).isNotNull();
        assertThat(MacOsTelemetryPushService.parseAndValidateDestination(
                "http://127.0.0.1:8080/api/telemetry")).isNotNull();
        assertThat(MacOsTelemetryPushService.parseAndValidateDestination(
                "http://[::1]:8080/api/telemetry")).isNotNull();

        assertThat(MacOsTelemetryPushService.parseAndValidateDestination(
                "http://network-monitor.onrender.com/api/telemetry")).isNull();
        assertThat(MacOsTelemetryPushService.parseAndValidateDestination(
                "http://192.168.1.50:8080/api/telemetry")).isNull();
        assertThat(MacOsTelemetryPushService.parseAndValidateDestination(
                "ftp://localhost:8080/api/telemetry")).isNull();
        assertThat(MacOsTelemetryPushService.parseAndValidateDestination(
                "http://localhost@evil.com/api/telemetry")).isNull();
        assertThat(MacOsTelemetryPushService.parseAndValidateDestination(
                "https://user:pass@network-monitor.onrender.com/api/telemetry")).isNull();

        MacOsTelemetryPushService nonHttpsRemotePush = new MacOsTelemetryPushService(
                telemetryService,
                jsonMapper,
                true,
                "http://network-monitor.onrender.com/api/telemetry",
                TEST_API_KEY);
        assertThat(nonHttpsRemotePush.pushSample(sampleRecord(1.0, 2.0, 0.0))).isFalse();
    }

    @Test
    void remoteErrorsTimeoutsAndConnectionRefusedDoNotCrashSchedulerOrBlockCollection(CapturedOutput output)
            throws Exception {
        // 1. Remote 500 error leaves local MacBook snapshot and history intact and actually reached the server
        AtomicInteger errorRequests = new AtomicInteger();
        HttpServer errorServer = startServer(exchange -> {
            errorRequests.incrementAndGet();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        try {
            String errorUrl = "http://127.0.0.1:" + errorServer.getAddress().getPort() + "/api/telemetry";
            TelemetryService telemetryService = new TelemetryService(jsonMapper, validator, "macos");
            MacOsTelemetryPushService pushService = new MacOsTelemetryPushService(
                    telemetryService, jsonMapper, true, errorUrl, TEST_API_KEY);
            MacOsTelemetryScheduler scheduler = new MacOsTelemetryScheduler(
                    stubCollector(), telemetryService, pushService);

            try {
                scheduler.pollMacBookTelemetry();

                assertThat(scheduler.getConsecutiveFailures()).isZero();
                assertThat(telemetryService.getLoadedRecords()).hasSize(1);
                assertThat(telemetryService.getRecentHistory(60)).hasSize(1);
                awaitCondition(() -> errorRequests.get() == 1
                        && output.getAll().contains("Remote telemetry endpoint rejected snapshot with HTTP 500"), 2_000);
            } finally {
                pushService.shutdown();
            }
        } finally {
            errorServer.stop(0);
        }

        // 2. Request timeout (HttpTimeoutException) fails safely without crashing scheduler and reaches slowServer
        CountDownLatch releaseSlowServer = new CountDownLatch(1);
        AtomicInteger slowRequests = new AtomicInteger();
        HttpServer slowServer = startServer(exchange -> {
            slowRequests.incrementAndGet();
            try {
                releaseSlowServer.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
        });
        try {
            String slowUrl = "http://127.0.0.1:" + slowServer.getAddress().getPort() + "/api/telemetry";
            TelemetryService telemetryService = new TelemetryService(jsonMapper, validator, "macos");
            HttpClient shortClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(150))
                    .build();
            MacOsTelemetryPushService timeoutPush = new MacOsTelemetryPushService(
                    telemetryService,
                    jsonMapper,
                    shortClient,
                    true,
                    slowUrl,
                    TEST_API_KEY,
                    Duration.ofMillis(150));
            MacOsTelemetryScheduler scheduler = new MacOsTelemetryScheduler(
                    stubCollector(), telemetryService, timeoutPush);

            try {
                scheduler.pollMacBookTelemetry();

                assertThat(scheduler.getConsecutiveFailures()).isZero();
                assertThat(telemetryService.getLoadedRecords()).hasSize(1);
                assertThat(telemetryService.getRecentHistory(60)).hasSize(1);
                awaitCondition(() -> slowRequests.get() == 1
                        && output.getAll().contains("Timed out pushing MacBook telemetry snapshot"), 2_000);
            } finally {
                timeoutPush.shutdown();
            }
        } finally {
            releaseSlowServer.countDown();
            slowServer.stop(0);
        }

        // 3. Connection refused fails safely without crashing
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        TelemetryService telemetryService = new TelemetryService(jsonMapper, validator, "macos");
        MacOsTelemetryPushService closedPortPush = new MacOsTelemetryPushService(
                telemetryService,
                jsonMapper,
                true,
                "http://127.0.0.1:" + closedPort + "/api/telemetry",
                TEST_API_KEY);
        try {
            assertThat(closedPortPush.pushSample(sampleRecord(1.0, 2.0, 0.0))).isFalse();
            assertThat(output.getAll()).doesNotContain(TEST_API_KEY);
        } finally {
            closedPortPush.shutdown();
        }
    }

    @Test
    void slowHttpPushDoesNotBlockStartupOrNextCollectionCycle(CapturedOutput output) throws Exception {
        CountDownLatch firstRequestEntered = new CountDownLatch(1);
        CountDownLatch releaseServer = new CountDownLatch(1);
        AtomicInteger requestsCompleted = new AtomicInteger();

        HttpServer slowServer = startServer(exchange -> {
            firstRequestEntered.countDown();
            try {
                releaseServer.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            byte[] resp = "{\"status\":\"ACCEPTED\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(202, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
            requestsCompleted.incrementAndGet();
        });

        try {
            String slowUrl = "http://127.0.0.1:" + slowServer.getAddress().getPort() + "/api/telemetry";
            TelemetryService telemetryService = new TelemetryService(jsonMapper, validator, "macos");
            MacOsTelemetryPushService pushService = new MacOsTelemetryPushService(
                    telemetryService, jsonMapper, true, slowUrl, TEST_API_KEY);
            MacOsTelemetryScheduler scheduler = new MacOsTelemetryScheduler(
                    stubCollector(), telemetryService, pushService);

            try {
                long startupStartNanos = System.nanoTime();
                scheduler.collectInitialSnapshot();
                long startupElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startupStartNanos);

                assertThat(startupElapsedMs).isLessThan(1_000L);
                assertThat(telemetryService.getLoadedRecords()).hasSize(1);
                assertThat(telemetryService.getRecentHistory(60)).hasSize(1);
                assertThat(firstRequestEntered.await(2, TimeUnit.SECONDS)).isTrue();

                // Second collection proceeds immediately while the initial HTTP request is still blocked
                long secondPollStartNanos = System.nanoTime();
                scheduler.pollMacBookTelemetry();
                long secondPollElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - secondPollStartNanos);

                assertThat(secondPollElapsedMs).isLessThan(1_000L);
                assertThat(scheduler.getConsecutiveFailures()).isZero();
                assertThat(telemetryService.getLoadedRecords()).hasSize(1);
                assertThat(telemetryService.getRecentHistory(60)).hasSize(2);

                releaseServer.countDown();
                awaitCondition(() -> requestsCompleted.get() == 2, 2_000);
            } finally {
                pushService.shutdown();
            }
            assertThat(pushService.isExecutorShutdown()).isTrue();
            assertThat(output.getAll()).doesNotContain(TEST_API_KEY);
        } finally {
            releaseServer.countDown();
            slowServer.stop(0);
        }
    }

    @Test
    void busyExecutorBoundsQueueToOneAndSkipsExcessPushesSafely(CapturedOutput output) throws Exception {
        CountDownLatch firstRequestEntered = new CountDownLatch(1);
        CountDownLatch releaseServer = new CountDownLatch(1);
        AtomicInteger requestsStarted = new AtomicInteger();
        AtomicInteger requestsCompleted = new AtomicInteger();

        HttpServer slowServer = startServer(exchange -> {
            requestsStarted.incrementAndGet();
            firstRequestEntered.countDown();
            try {
                releaseServer.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
            requestsCompleted.incrementAndGet();
        });

        try {
            String slowUrl = "http://127.0.0.1:" + slowServer.getAddress().getPort() + "/api/telemetry";
            TelemetryService telemetryService = new TelemetryService(jsonMapper, validator, "macos");
            MacOsTelemetryPushService pushService = new MacOsTelemetryPushService(
                    telemetryService, jsonMapper, true, slowUrl, TEST_API_KEY);

            try {
                // 1 active push
                assertThat(pushService.pushSampleAsync(sampleRecord(1.0, 2.0, 0.0))).isTrue();
                assertThat(firstRequestEntered.await(2, TimeUnit.SECONDS)).isTrue();

                // 1 queued push (queue capacity = 1)
                assertThat(pushService.pushSampleAsync(sampleRecord(2.0, 4.0, 0.0))).isTrue();
                assertThat(pushService.getQueuedPushCount()).isEqualTo(1);

                // Excess pushes are rejected safely without expanding queue
                assertThat(pushService.pushSampleAsync(sampleRecord(3.0, 6.0, 0.0))).isFalse();
                assertThat(pushService.pushSampleAsync(sampleRecord(4.0, 8.0, 0.0))).isFalse();
                assertThat(pushService.getQueuedPushCount()).isEqualTo(1);
                assertThat(output.getAll()).contains("Skipping MacBook telemetry push because the push queue is full");
                assertThat(output.getAll()).doesNotContain(TEST_API_KEY);

                releaseServer.countDown();
                awaitCondition(() -> requestsCompleted.get() == 2, 2_000);
                assertThat(requestsStarted.get()).isEqualTo(2);
                assertThat(pushService.getQueuedPushCount()).isZero();
            } finally {
                pushService.shutdown();
            }
        } finally {
            releaseServer.countDown();
            slowServer.stop(0);
        }
    }

    @Test
    void collectedSnapshotWithLongHostnamePassesTelemetryIngestRequestValidation() throws Exception {
        String longHostname = "sheetals-macbook-air-" + "z".repeat(140) + ".local";
        MacOsTelemetryCollectorService longHostCollector = new MacOsTelemetryCollectorService(
                new MacBookMonitoringProperties(),
                command -> switch (command.get(0)) {
                    case "sysctl" -> new CommandResult(true, 0, "8589934592\n");
                    case "vm_stat" -> new CommandResult(true, 0, """
                            Mach Virtual Memory Statistics: (page size of 16384 bytes)
                            Pages active: 90000.
                            Pages wired down: 120000.
                            Pages occupied by compressor: 52144.
                            """);
                    case "ifconfig" -> new CommandResult(true, 0, """
                            en0: flags=8863<UP,BROADCAST,SMART,RUNNING,SIMPLEX,MULTICAST> mtu 1500
                            \tinet 192.168.1.42 netmask 0xffffff00 broadcast 192.168.1.255
                            \tstatus: active
                            """);
                    case "netstat" -> new CommandResult(true, 0, """
                            Name       Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                            en0        1500  <Link#11>   2e:d7:38:d5:a4:ba 1000     0 100000 500     0 50000     0
                            """);
                    case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
                    default -> new CommandResult(false, 1, "");
                },
                () -> 0.25,
                () -> 1_000_000_000L,
                () -> longHostname,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        TelemetryRecord collected = longHostCollector.collectSnapshot();
        assertThat(collected.getDeviceName().length()).isLessThanOrEqualTo(128);

        String json = jsonMapper.writeValueAsString(collected);
        TelemetryIngestRequest dto = jsonMapper.readValue(json, TelemetryIngestRequest.class);
        assertThat(validator.validate(dto)).isEmpty();
    }

    private void awaitCondition(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() >= deadline) {
                throw new AssertionError("Condition not met within " + timeoutMs + " ms");
            }
            Thread.sleep(15);
        }
    }

    private MacOsTelemetryCollectorService stubCollector() {
        SystemCommandExecutor executor = command -> switch (command.get(0)) {
            case "sysctl" -> new CommandResult(true, 0, "8589934592\n");
            case "vm_stat" -> new CommandResult(true, 0, """
                    Mach Virtual Memory Statistics: (page size of 16384 bytes)
                    Pages active: 90000.
                    Pages wired down: 120000.
                    Pages occupied by compressor: 52144.
                    """);
            case "ifconfig" -> new CommandResult(true, 0, """
                    en0: flags=8863<UP,BROADCAST,SMART,RUNNING,SIMPLEX,MULTICAST> mtu 1500
                    \tinet 192.168.1.42 netmask 0xffffff00 broadcast 192.168.1.255
                    \tstatus: active
                    """);
            case "netstat" -> new CommandResult(true, 0, """
                    Name       Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                    en0        1500  <Link#11>   2e:d7:38:d5:a4:ba 1000     0 100000 500     0 50000     0
                    """);
            case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
            default -> new CommandResult(false, 1, "");
        };

        return new MacOsTelemetryCollectorService(
                new MacBookMonitoringProperties(),
                executor,
                () -> 0.25,
                () -> 1_000_000_000L,
                () -> "Sheetals-MacBook-Air.local",
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));
    }

    private TelemetryRecord sampleRecord(Double uploadMbps, Double downloadMbps, Double packetLoss) {
        Double total = (uploadMbps != null && downloadMbps != null) ? uploadMbps + downloadMbps : null;
        TelemetryRecord record = new TelemetryRecord(
                "SHEETALS-MACBOOK-AIR",
                "Sheetals-MacBook-Air",
                "192.168.1.42",
                FIXED_TIME,
                27.5,
                64.2,
                total,
                packetLoss,
                DeviceStatus.ONLINE);
        record.setUploadBandwidthMbps(uploadMbps);
        record.setDownloadBandwidthMbps(downloadMbps);
        return record;
    }

    private HttpServer startServer(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/telemetry", handler);
        server.start();
        return server;
    }

    @EnableConfigurationProperties(MacBookMonitoringProperties.class)
    static class EmptyTestConfig {
    }
}
