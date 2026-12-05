package com.telemetry.networkmonitor.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configurable warning and critical thresholds for telemetry anomaly detection.
 * <ul>
 *   <li>{@code cpu}, {@code memory}, and {@code packetLoss} thresholds are percentages ({@code 0.0 - 100.0%}).</li>
 *   <li>{@code bandwidth} thresholds are in megabits per second ({@code Mbps}, non-negative).</li>
 * </ul>
 */
@Component
@ConfigurationProperties(prefix = "telemetry.anomaly")
public class AnomalyThresholdsProperties {

    private static final double MAX_PERCENTAGE = 100.0;

    /** CPU usage thresholds in percent (%). */
    private MetricThreshold cpu = new MetricThreshold(75.0, 90.0);

    /** Memory usage thresholds in percent (%). */
    private MetricThreshold memory = new MetricThreshold(75.0, 90.0);

    /** Packet loss thresholds in percent (%). */
    private MetricThreshold packetLoss = new MetricThreshold(1.0, 5.0);

    /** Network bandwidth thresholds in Mbps. */
    private MetricThreshold bandwidth = new MetricThreshold(850.0, 950.0);

    @PostConstruct
    public void validateConfiguration() {
        validateThreshold("cpu", cpu, true);
        validateThreshold("memory", memory, true);
        validateThreshold("packetLoss", packetLoss, true);
        validateThreshold("bandwidth", bandwidth, false);
    }

    public MetricThreshold getCpu() {
        return cpu;
    }

    public void setCpu(MetricThreshold cpu) {
        this.cpu = cpu;
    }

    public MetricThreshold getMemory() {
        return memory;
    }

    public void setMemory(MetricThreshold memory) {
        this.memory = memory;
    }

    public MetricThreshold getPacketLoss() {
        return packetLoss;
    }

    public void setPacketLoss(MetricThreshold packetLoss) {
        this.packetLoss = packetLoss;
    }

    public MetricThreshold getBandwidth() {
        return bandwidth;
    }

    public void setBandwidth(MetricThreshold bandwidth) {
        this.bandwidth = bandwidth;
    }

    private void validateThreshold(String name, MetricThreshold threshold, boolean percentage) {
        if (threshold == null) {
            throw new IllegalStateException("Anomaly threshold configuration must not be null for: " + name);
        }
        double warning = threshold.getWarning();
        double critical = threshold.getCritical();

        if (!Double.isFinite(warning) || !Double.isFinite(critical)) {
            throw new IllegalStateException("Anomaly thresholds must be finite numbers for: " + name);
        }
        if (warning < 0.0 || critical < 0.0) {
            throw new IllegalStateException("Anomaly thresholds must be non-negative for: " + name);
        }
        if (percentage && (warning > MAX_PERCENTAGE || critical > MAX_PERCENTAGE)) {
            throw new IllegalStateException(
                    "Percentage thresholds must not exceed 100.0% for: " + name);
        }
        if (warning > critical) {
            throw new IllegalStateException(
                    "Warning threshold must not exceed critical threshold for: " + name);
        }
    }

    /**
     * Warning and critical threshold pair for a single telemetry metric.
     */
    public static class MetricThreshold {

        private double warning;
        private double critical;

        public MetricThreshold() {
        }

        public MetricThreshold(double warning, double critical) {
            this.warning = warning;
            this.critical = critical;
        }

        public double getWarning() {
            return warning;
        }

        public void setWarning(double warning) {
            this.warning = warning;
        }

        public double getCritical() {
            return critical;
        }

        public void setCritical(double critical) {
            this.critical = critical;
        }
    }
}
