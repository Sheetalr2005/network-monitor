package com.telemetry.networkmonitor.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for shared-token agent authentication on ingestion endpoints.
 */
@Component
@ConfigurationProperties(prefix = "telemetry.security")
public class TelemetrySecurityProperties {

    private boolean requireAuth = true;
    private String agentToken = "";

    public boolean isRequireAuth() {
        return requireAuth;
    }

    public void setRequireAuth(boolean requireAuth) {
        this.requireAuth = requireAuth;
    }

    public String getAgentToken() {
        return agentToken;
    }

    public void setAgentToken(String agentToken) {
        this.agentToken = agentToken;
    }
}
