package com.telemetry.networkmonitor.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.telemetry.networkmonitor.config.LocalHttpsConnectorConfig;
import com.telemetry.networkmonitor.config.TelemetrySecurityProperties;
import com.telemetry.networkmonitor.dto.PairingInfoResponse;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Manages shared-token agent authentication, local-network LAN IP discovery, and QR pairing payloads.
 */
@Service
public class PairingService {

    private static final Logger log = LoggerFactory.getLogger(PairingService.class);
    private static final int QR_IMAGE_SIZE = 280;
    private static final String PROTOCOL_VERSION = "network-monitor-v1";

    private final TelemetrySecurityProperties securityProperties;
    private final ObjectMapper objectMapper;
    private final int configuredPort;
    private final LocalHttpsConnectorConfig localHttpsConfig;
    private volatile int activePort;
    private volatile String effectiveAgentToken;

    public PairingService(
            TelemetrySecurityProperties securityProperties,
            ObjectMapper objectMapper,
            @Value("${server.port:8081}") int configuredPort) {
        this(securityProperties, objectMapper, configuredPort, null);
    }

    @Autowired
    public PairingService(
            TelemetrySecurityProperties securityProperties,
            ObjectMapper objectMapper,
            @Value("${server.port:8081}") int configuredPort,
            ObjectProvider<LocalHttpsConnectorConfig> localHttpsConfigProvider) {
        this.securityProperties = Objects.requireNonNull(
                securityProperties, "TelemetrySecurityProperties must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");
        this.configuredPort = configuredPort;
        this.localHttpsConfig = localHttpsConfigProvider != null
                ? localHttpsConfigProvider.getIfAvailable()
                : null;
        this.activePort = configuredPort;
    }

    @PostConstruct
    public void initializeToken() {
        String configured = securityProperties.getAgentToken();
        if (configured != null && !configured.isBlank()) {
            this.effectiveAgentToken = configured.trim();
            log.info("Agent authentication initialized using configured telemetry.security.agent-token");
        } else {
            byte[] randomBytes = new byte[18];
            new SecureRandom().nextBytes(randomBytes);
            this.effectiveAgentToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
            log.info("Generated ephemeral runtime pairing/agent token: {}", this.effectiveAgentToken);
        }
    }

    @EventListener
    public void onWebServerInitialized(WebServerInitializedEvent event) {
        int port = event.getWebServer().getPort();
        if (port > 0) {
            this.activePort = port;
        }
        String lanIp = resolveLanIpv4();
        log.info("Local dashboard & pairing ready at http://{}:{}", lanIp, this.activePort);
        if (localHttpsConfig != null && localHttpsConfig.isHttpsActive()) {
            log.info("Local HTTPS pairing ready at https://{}:{}", lanIp, localHttpsConfig.getHttpsPort());
        }
    }

    public boolean isAuthRequired() {
        return securityProperties.isRequireAuth();
    }

    public String getEffectiveAgentToken() {
        if (effectiveAgentToken == null) {
            initializeToken();
        }
        return effectiveAgentToken;
    }

    /**
     * Validates an incoming agent token using constant-time byte comparison.
     */
    public boolean isAuthorized(String agentTokenHeader, String authorizationHeader) {
        if (!securityProperties.isRequireAuth()) {
            return true;
        }
        String candidate = extractToken(agentTokenHeader, authorizationHeader);
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        byte[] expectedBytes = getEffectiveAgentToken().getBytes(StandardCharsets.UTF_8);
        byte[] candidateBytes = candidate.trim().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, candidateBytes);
    }

    private String extractToken(String agentTokenHeader, String authorizationHeader) {
        if (agentTokenHeader != null && !agentTokenHeader.isBlank()) {
            return agentTokenHeader;
        }
        if (authorizationHeader != null && authorizationHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return authorizationHeader.substring(7);
        }
        return null;
    }

    public PairingInfoResponse getPairingInfo() {
        String lanIp = resolveLanIpv4();
        int port = activePort > 0 ? activePort : configuredPort;
        String baseUrl = "http://" + lanIp + ":" + port;
        String token = getEffectiveAgentToken();
        String mobilePageUrl = baseUrl + "/mobile.html";
        String mobileConnectUrl = mobilePageUrl
                + "#token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);

        boolean httpsEnabled = localHttpsConfig != null && localHttpsConfig.isHttpsActive();
        Integer httpsPort = httpsEnabled ? localHttpsConfig.getHttpsPort() : null;
        String httpsBaseUrl = httpsEnabled ? ("https://" + lanIp + ":" + httpsPort) : null;
        String httpsMobilePageUrl = httpsEnabled ? (httpsBaseUrl + "/mobile.html") : null;
        String httpsMobileConnectUrl = httpsEnabled
                ? (httpsMobilePageUrl + "#token=" + URLEncoder.encode(token, StandardCharsets.UTF_8))
                : null;

        Map<String, Object> payloadMap = new LinkedHashMap<>();
        payloadMap.put("protocol", PROTOCOL_VERSION);
        payloadMap.put("baseUrl", baseUrl);
        payloadMap.put("mobilePageUrl", mobilePageUrl);
        payloadMap.put("mobileConnectUrl", mobileConnectUrl);
        if (httpsEnabled) {
            payloadMap.put("httpsEnabled", true);
            payloadMap.put("httpsBaseUrl", httpsBaseUrl);
            payloadMap.put("httpsMobilePageUrl", httpsMobilePageUrl);
            payloadMap.put("httpsMobileConnectUrl", httpsMobileConnectUrl);
        }
        payloadMap.put("token", token);
        String payloadJson = objectMapper.writeValueAsString(payloadMap);

        return new PairingInfoResponse(
                lanIp,
                port,
                baseUrl,
                token,
                securityProperties.isRequireAuth(),
                payloadJson,
                "/api/pairing/qr",
                mobilePageUrl,
                mobileConnectUrl,
                httpsEnabled,
                httpsPort,
                httpsBaseUrl,
                httpsMobilePageUrl,
                httpsMobileConnectUrl);
    }

    /**
     * Generates a PNG QR code encoding the dedicated mobile browser connection URL.
     * Uses HTTPS automatically when local TLS is configured (unless disabled), otherwise HTTP.
     */
    public byte[] generatePairingQrPng() {
        PairingInfoResponse info = getPairingInfo();
        String qrContent = (info.httpsEnabled()
                && localHttpsConfig != null
                && localHttpsConfig.isPreferHttpsPairing()
                && info.httpsMobileConnectUrl() != null)
                ? info.httpsMobileConnectUrl()
                : info.mobileConnectUrl();
        try {
            QRCodeWriter writer = new QRCodeWriter();
            Map<EncodeHintType, Object> hints = Map.of(
                    EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                    EncodeHintType.MARGIN, 1);
            BitMatrix matrix = writer.encode(qrContent, BarcodeFormat.QR_CODE, QR_IMAGE_SIZE, QR_IMAGE_SIZE, hints);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (WriterException | IOException ex) {
            throw new IllegalStateException("Failed to generate pairing QR code", ex);
        }
    }

    /**
     * Resolves the host's primary non-loopback LAN IPv4 address dynamically.
     */
    public String resolveLanIpv4() {
        try {
            List<InterfaceCandidate> candidates = new ArrayList<>();
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback() || nif.isPointToPoint() || nif.isVirtual()) {
                    continue;
                }
                String name = nif.getName() == null ? "" : nif.getName().toLowerCase(Locale.ROOT);
                if (isIgnoredInterfaceName(name)) {
                    continue;
                }
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address ipv4 && !ipv4.isLoopbackAddress() && !ipv4.isLinkLocalAddress()) {
                        candidates.add(new InterfaceCandidate(name, ipv4.getHostAddress(), priorityFor(name, ipv4)));
                    }
                }
            }
            if (!candidates.isEmpty()) {
                candidates.sort(Comparator.comparingInt(InterfaceCandidate::priority)
                        .thenComparing(InterfaceCandidate::name));
                return candidates.get(0).ip();
            }
            InetAddress localHost = InetAddress.getLocalHost();
            if (localHost instanceof Inet4Address ipv4 && !ipv4.isLoopbackAddress()) {
                return ipv4.getHostAddress();
            }
        } catch (SocketException | java.net.UnknownHostException ex) {
            log.debug("Unable to enumerate LAN interfaces cleanly: {}", ex.getMessage());
        }
        return "127.0.0.1";
    }

    private static boolean isIgnoredInterfaceName(String name) {
        return name.startsWith("utun")
                || name.startsWith("awdl")
                || name.startsWith("llw")
                || name.startsWith("bridge")
                || name.startsWith("lo")
                || name.startsWith("gif")
                || name.startsWith("stf")
                || name.startsWith("anpi")
                || name.startsWith("ap");
    }

    private static int priorityFor(String name, Inet4Address addr) {
        int base = addr.isSiteLocalAddress() ? 0 : 10;
        if ("en0".equals(name)) {
            return base;
        }
        if (name.startsWith("en") || name.startsWith("wlan") || name.startsWith("eth")) {
            return base + 1;
        }
        return base + 5;
    }

    private record InterfaceCandidate(String name, String ip, int priority) {
    }
}
