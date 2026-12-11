package com.telemetry.networkmonitor.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for optional dual-connector local HTTPS support on LAN.
 * HTTP remains enabled on {@code server.port} for collectors, while TLS runs on {@code port}
 * when a local PKCS12 keystore exists, unlocking Secure Context browser APIs on Android/iOS.
 */
@ConfigurationProperties(prefix = "telemetry.https")
public class LocalHttpsProperties {

    private boolean enabled = true;
    private int port = 8443;
    private String keyStorePath = "config/local-keystore.p12";
    private String keyStorePassword = "";
    private String keyStoreType = "PKCS12";
    private String keyAlias = "network-monitor";
    private boolean preferHttpsPairing = false;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getKeyStorePath() {
        return keyStorePath;
    }

    public void setKeyStorePath(String keyStorePath) {
        this.keyStorePath = keyStorePath;
    }

    public String getKeyStorePassword() {
        return keyStorePassword;
    }

    public void setKeyStorePassword(String keyStorePassword) {
        this.keyStorePassword = keyStorePassword;
    }

    public String getKeyStoreType() {
        return keyStoreType;
    }

    public void setKeyStoreType(String keyStoreType) {
        this.keyStoreType = keyStoreType;
    }

    public String getKeyAlias() {
        return keyAlias;
    }

    public void setKeyAlias(String keyAlias) {
        this.keyAlias = keyAlias;
    }

    public boolean isPreferHttpsPairing() {
        return preferHttpsPairing;
    }

    public void setPreferHttpsPairing(boolean preferHttpsPairing) {
        this.preferHttpsPairing = preferHttpsPairing;
    }
}
