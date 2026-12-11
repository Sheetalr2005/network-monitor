package com.telemetry.networkmonitor.config;

import org.apache.catalina.connector.Connector;
import org.apache.coyote.http11.Http11NioProtocol;
import org.apache.tomcat.util.net.SSLHostConfig;
import org.apache.tomcat.util.net.SSLHostConfigCertificate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Registers an optional local TLS connector (default port 8443) alongside the primary HTTP
 * connector when a local PKCS12 keystore is present. Allows Android Chrome and iPhone Safari to
 * open /mobile.html in a Secure Context (window.isSecureContext === true).
 */
@Configuration
@EnableConfigurationProperties(LocalHttpsProperties.class)
public class LocalHttpsConnectorConfig {

    private static final Logger log = LoggerFactory.getLogger(LocalHttpsConnectorConfig.class);

    private final AtomicBoolean httpsActive = new AtomicBoolean(false);
    private final LocalHttpsProperties props;

    public LocalHttpsConnectorConfig(LocalHttpsProperties props) {
        this.props = props;
    }

    public boolean isHttpsActive() {
        return httpsActive.get();
    }

    public int getHttpsPort() {
        return props.getPort();
    }

    public boolean isPreferHttpsPairing() {
        return props.isPreferHttpsPairing();
    }

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> localHttpsConnectorCustomizer() {
        return factory -> {
            httpsActive.set(false);
            if (!props.isEnabled()) {
                return;
            }
            if (props.getKeyStorePath() == null || props.getKeyStorePath().isBlank()) {
                return;
            }
            Path keystorePath = Path.of(props.getKeyStorePath().trim()).toAbsolutePath();
            if (!Files.isRegularFile(keystorePath)) {
                log.info("Local HTTPS keystore not found at {}; running HTTP only. "
                        + "Run ./scripts/generate-local-https.sh to enable HTTPS on port {} for Android/iOS Secure Context APIs.",
                        keystorePath, props.getPort());
                return;
            }
            if (props.getKeyStorePassword() == null || props.getKeyStorePassword().isBlank()) {
                log.warn("Local HTTPS keystore found at {} but telemetry.https.key-store-password is empty; skipping HTTPS connector.",
                        keystorePath);
                return;
            }

            Connector connector = new Connector(Http11NioProtocol.class.getName());
            connector.setScheme("https");
            connector.setSecure(true);
            connector.setPort(props.getPort());

            Http11NioProtocol protocol = (Http11NioProtocol) connector.getProtocolHandler();
            protocol.setSSLEnabled(true);

            SSLHostConfig sslHostConfig = new SSLHostConfig();
            SSLHostConfigCertificate certificate = new SSLHostConfigCertificate(
                    sslHostConfig, SSLHostConfigCertificate.Type.UNDEFINED);
            certificate.setCertificateKeystoreFile(keystorePath.toString());
            certificate.setCertificateKeystorePassword(props.getKeyStorePassword());
            certificate.setCertificateKeystoreType(props.getKeyStoreType());
            if (props.getKeyAlias() != null && !props.getKeyAlias().isBlank()) {
                certificate.setCertificateKeyAlias(props.getKeyAlias());
            }
            sslHostConfig.addCertificate(certificate);
            protocol.addSslHostConfig(sslHostConfig);

            factory.addAdditionalConnectors(connector);
            httpsActive.set(true);
            log.info("Local HTTPS connector enabled on port {} using keystore {}", props.getPort(), keystorePath);
        };
    }
}
