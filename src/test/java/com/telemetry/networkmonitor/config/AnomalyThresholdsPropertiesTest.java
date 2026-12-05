package com.telemetry.networkmonitor.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class AnomalyThresholdsPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(TestConfiguration.class);

    @Test
    void bindsThresholdsFromApplicationPropertiesOnStartup() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            AnomalyThresholdsProperties properties = context.getBean(AnomalyThresholdsProperties.class);

            assertThat(properties.getCpu().getWarning()).isEqualTo(75.0);
            assertThat(properties.getCpu().getCritical()).isEqualTo(90.0);
            assertThat(properties.getMemory().getWarning()).isEqualTo(75.0);
            assertThat(properties.getMemory().getCritical()).isEqualTo(90.0);
            assertThat(properties.getPacketLoss().getWarning()).isEqualTo(1.0);
            assertThat(properties.getPacketLoss().getCritical()).isEqualTo(5.0);
            assertThat(properties.getBandwidth().getWarning()).isEqualTo(850.0);
            assertThat(properties.getBandwidth().getCritical()).isEqualTo(950.0);
        });
    }

    @Test
    void bindsValidCustomOverridesIncludingBoundaryPercentagesAndBandwidthAboveHundred() {
        contextRunner
                .withPropertyValues(
                        "telemetry.anomaly.cpu.warning=0.0",
                        "telemetry.anomaly.cpu.critical=100.0",
                        "telemetry.anomaly.bandwidth.warning=2000.0",
                        "telemetry.anomaly.bandwidth.critical=5000.0")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    AnomalyThresholdsProperties properties = context.getBean(AnomalyThresholdsProperties.class);

                    assertThat(properties.getCpu().getWarning()).isEqualTo(0.0);
                    assertThat(properties.getCpu().getCritical()).isEqualTo(100.0);
                    assertThat(properties.getBandwidth().getWarning()).isEqualTo(2000.0);
                    assertThat(properties.getBandwidth().getCritical()).isEqualTo(5000.0);
                });
    }

    @Test
    void failsContextStartupWhenPercentageThresholdsExceedHundred() {
        contextRunner
                .withPropertyValues("telemetry.anomaly.cpu.critical=100.01")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("Percentage thresholds must not exceed 100.0%");
                });

        contextRunner
                .withPropertyValues("telemetry.anomaly.memory.warning=110.0", "telemetry.anomaly.memory.critical=120.0")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("Percentage thresholds must not exceed 100.0%");
                });

        contextRunner
                .withPropertyValues("telemetry.anomaly.packet-loss.critical=105.0")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("Percentage thresholds must not exceed 100.0%");
                });
    }

    @Test
    void failsContextStartupWhenThresholdsAreNegativeOrInverted() {
        contextRunner
                .withPropertyValues("telemetry.anomaly.bandwidth.warning=-1.0")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("non-negative");
                });

        contextRunner
                .withPropertyValues("telemetry.anomaly.cpu.warning=95.0", "telemetry.anomaly.cpu.critical=80.0")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("Warning threshold must not exceed critical threshold");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AnomalyThresholdsProperties.class)
    static class TestConfiguration {
    }
}
