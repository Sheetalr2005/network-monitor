package com.telemetry.networkmonitor.config;

import com.telemetry.networkmonitor.config.MacBookMonitoringProperties.PacketLossProbe;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.service.MacOsTelemetryCollectorService;
import com.telemetry.networkmonitor.service.MacOsTelemetryScheduler;
import com.telemetry.networkmonitor.service.SystemCommandExecutor;
import com.telemetry.networkmonitor.service.SystemCommandExecutor.CommandResult;
import com.telemetry.networkmonitor.service.TelemetryService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MacBookMonitoringPropertiesTest {

    private final ApplicationContextRunner baseContextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    ValidationAutoConfiguration.class))
            .withUserConfiguration(TelemetryTestConfig.class);

    @Test
    void validatesDefaultAndBoundaryProperties() {
        MacBookMonitoringProperties defaults = new MacBookMonitoringProperties();
        defaults.validateConfiguration();
        assertThat(defaults.getEffectiveProbeCommandTimeoutMs()).isEqualTo(8000L);

        MacBookMonitoringProperties maxProbe = new MacBookMonitoringProperties();
        maxProbe.getPacketLossProbe().setCount(10);
        maxProbe.getPacketLossProbe().setTimeoutMs(5000);
        maxProbe.validateConfiguration();
        assertThat(maxProbe.getEffectiveProbeCommandTimeoutMs())
                .isEqualTo(MacBookMonitoringProperties.MAX_PROBE_COMMAND_TIMEOUT_MS);
    }

    @Test
    void rejectsInvalidConfigurationBoundaries() {
        MacBookMonitoringProperties blankIface = new MacBookMonitoringProperties();
        blankIface.setInterfaceName("  ");
        assertThatThrownBy(blankIface::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("interface name");

        MacBookMonitoringProperties shortInterval = new MacBookMonitoringProperties();
        shortInterval.setCollectionIntervalMs(500L);
        assertThatThrownBy(shortInterval::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("collection interval");

        MacBookMonitoringProperties nullProbe = new MacBookMonitoringProperties();
        nullProbe.setPacketLossProbe(null);
        assertThatThrownBy(nullProbe::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Packet loss probe");

        MacBookMonitoringProperties blankTarget = new MacBookMonitoringProperties();
        blankTarget.getPacketLossProbe().setTarget(" ");
        assertThatThrownBy(blankTarget::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("target");

        MacBookMonitoringProperties invalidCount = new MacBookMonitoringProperties();
        invalidCount.getPacketLossProbe().setCount(11);
        assertThatThrownBy(invalidCount::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("between 1 and 10");

        MacBookMonitoringProperties lowTimeout = new MacBookMonitoringProperties();
        lowTimeout.getPacketLossProbe().setTimeoutMs(50);
        assertThatThrownBy(lowTimeout::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("between 100 and 5000");

        MacBookMonitoringProperties highTimeout = new MacBookMonitoringProperties();
        highTimeout.getPacketLossProbe().setTimeoutMs(5001);
        assertThatThrownBy(highTimeout::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("between 100 and 5000");

        // Disabled probe ignores target/count/timeout bounds
        MacBookMonitoringProperties disabledProbe = new MacBookMonitoringProperties();
        PacketLossProbe probe = new PacketLossProbe();
        probe.setEnabled(false);
        probe.setTarget("");
        disabledProbe.setPacketLossProbe(probe);
        disabledProbe.validateConfiguration();
    }

    @Test
    void sampleModeLoadsSampleDatasetAndDoesNotRegisterScheduler() {
        baseContextRunner
                .withPropertyValues("telemetry.source.mode=sample")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(MacOsTelemetryScheduler.class);

                    TelemetryService telemetryService = context.getBean(TelemetryService.class);
                    assertThat(telemetryService.getLoadedRecords()).hasSize(6);
                    assertThat(context.getBean(StubExecutorTracker.class).invocations.get()).isZero();
                });
    }

    @Test
    void macosModeRegistersSchedulerSkipsSamplePreloadAndUsesMockedCollectorWithoutLiveOsCalls() {
        baseContextRunner
                .withPropertyValues(
                        "telemetry.source.mode=macos",
                        "telemetry.macbook.interface-name=en0",
                        "telemetry.macbook.collection-interval-ms=60000",
                        "telemetry.macbook.device-id=TEST-MACBOOK")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(MacOsTelemetryScheduler.class);

                    TelemetryService telemetryService = context.getBean(TelemetryService.class);
                    assertThat(telemetryService.getLoadedRecords()).hasSize(1);
                    assertThat(telemetryService.getLoadedRecords().get(0).getDeviceId()).isEqualTo("TEST-MACBOOK");
                    assertThat(telemetryService.getLoadedRecords().get(0).getDeviceStatus())
                            .isEqualTo(DeviceStatus.ONLINE);
                    assertThat(telemetryService.getRecentHistory(60)).hasSize(1);
                    assertThat(telemetryService.getRecentHistory(60).get(0).getUploadBandwidthMbps()).isNull();
                    assertThat(telemetryService.getRecentHistory(60).get(0).getDownloadBandwidthMbps()).isNull();
                    assertThat(context.getBean(StubExecutorTracker.class).invocations.get()).isGreaterThan(0);
                });
    }

    @Test
    void ingestModeInitializesEmptyWithoutSamplePreloadSchedulerOrOsCommands() {
        baseContextRunner
                .withPropertyValues("telemetry.source.mode=ingest")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(MacOsTelemetryScheduler.class);

                    TelemetryService telemetryService = context.getBean(TelemetryService.class);
                    assertThat(telemetryService.getSourceMode()).isEqualTo("ingest");
                    assertThat(telemetryService.getLoadedRecords()).isEmpty();
                    assertThat(telemetryService.getRecentHistory(60)).isEmpty();
                    assertThat(context.getBean(StubExecutorTracker.class).invocations.get()).isZero();
                });
    }

    @Test
    void mainApplicationPropertiesDefaultToPort8080AndSupportRenderEnvironmentOverrides() throws IOException {
        ResourcePropertySource mainProperties = new ResourcePropertySource(
                "main-application-properties",
                new FileSystemResource("src/main/resources/application.properties"));

        new ApplicationContextRunner()
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addLast(mainProperties))
                .run(context -> {
                    assertThat(context.getEnvironment().getProperty("server.address")).isEqualTo("0.0.0.0");
                    assertThat(context.getEnvironment().getProperty("server.port")).isEqualTo("8080");
                    assertThat(context.getEnvironment().getProperty("telemetry.source.mode")).isEqualTo("macos");
                    assertThat(context.getEnvironment().getProperty("telemetry.push.enabled")).isEqualTo("false");
                });

        baseContextRunner
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addLast(mainProperties))
                .withPropertyValues(
                        "PORT=10000",
                        "TELEMETRY_SOURCE_MODE=ingest")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getEnvironment().getProperty("server.address")).isEqualTo("0.0.0.0");
                    assertThat(context.getEnvironment().getProperty("server.port")).isEqualTo("10000");
                    assertThat(context.getBean(TelemetryService.class).getSourceMode()).isEqualTo("ingest");
                    assertThat(context).doesNotHaveBean(MacOsTelemetryScheduler.class);
                    assertThat(context.getBean(StubExecutorTracker.class).invocations.get()).isZero();
                });
    }

    @Test
    void invalidSourceModeFailsContextStartupImmediately() {
        baseContextRunner
                .withPropertyValues("telemetry.source.mode=invalid-mode")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("Invalid telemetry.source.mode");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(MacBookMonitoringProperties.class)
    @Import({TelemetryService.class, MacOsTelemetryCollectorService.class, MacOsTelemetryScheduler.class})
    static class TelemetryTestConfig {

        @Bean
        StubExecutorTracker stubExecutorTracker() {
            return new StubExecutorTracker();
        }

        @Bean
        @Primary
        SystemCommandExecutor stubCommandExecutor(StubExecutorTracker tracker) {
            return new SystemCommandExecutor() {
                @Override
                public CommandResult execute(java.util.List<String> command) {
                    return execute(command, DEFAULT_TIMEOUT_MS);
                }

                @Override
                public CommandResult execute(java.util.List<String> command, long timeoutMs) {
                    tracker.invocations.incrementAndGet();
                    return switch (command.get(0)) {
                        case "sysctl" -> new CommandResult(true, 0, "8589934592\n");
                        case "vm_stat" -> new CommandResult(true, 0, """
                                Mach Virtual Memory Statistics: (page size of 16384 bytes)
                                Pages active: 90000.
                                Pages wired down: 120000.
                                Pages occupied by compressor: 52144.
                                """);
                        case "ifconfig" -> new CommandResult(true, 0, """
                                en0: flags=8863<UP,BROADCAST,SMART,RUNNING,SIMPLEX,MULTICAST> mtu 1500
                                \tinet 192.168.1.50 netmask 0xffffff00 broadcast 192.168.1.255
                                \tstatus: active
                                """);
                        case "netstat" -> new CommandResult(true, 0, """
                                Name       Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                                en0        1500  <Link#11>   2e:d7:38:d5:a4:ba 1000     0 100000 500     0 50000     0
                                """);
                        case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
                        case "hostname" -> new CommandResult(true, 0, "Test-MacBook.local\n");
                        default -> new CommandResult(false, 1, "");
                    };
                }
            };
        }
    }

    static class StubExecutorTracker {
        final AtomicInteger invocations = new AtomicInteger();
    }
}
