package com.telemetry.networkmonitor.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties when running the Mac collector in remote {@code mac-agent} mode.
 */
@Component
@ConfigurationProperties(prefix = "telemetry.agent")
public class TelemetryAgentProperties {

    private String serverUrl = "";
    private String token = "";
    private long requestTimeoutMs = 5000L;

    public String getServerUrl() {
        return serverUrl;
    }

    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public long getRequestTimeoutMs() {
        return requestTimeoutMs;
    }

    public void setRequestTimeoutMs(long requestTimeoutMs) {
        this.requestTimeoutMs = requestTimeoutMs;
    }
}
