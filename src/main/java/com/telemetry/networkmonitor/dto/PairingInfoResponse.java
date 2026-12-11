package com.telemetry.networkmonitor.dto;

/**
 * Local-network pairing metadata exposed to the dashboard for mobile browser QR pairing.
 */
public record PairingInfoResponse(
        String lanIp,
        int port,
        String baseUrl,
        String agentToken,
        boolean authRequired,
        String pairingPayloadJson,
        String qrCodeUrl,
        String mobilePageUrl,
        String mobileConnectUrl,
        boolean httpsEnabled,
        Integer httpsPort,
        String httpsBaseUrl,
        String httpsMobilePageUrl,
        String httpsMobileConnectUrl) {

    public PairingInfoResponse(
            String lanIp,
            int port,
            String baseUrl,
            String agentToken,
            boolean authRequired,
            String pairingPayloadJson,
            String qrCodeUrl,
            String mobilePageUrl,
            String mobileConnectUrl) {
        this(
                lanIp,
                port,
                baseUrl,
                agentToken,
                authRequired,
                pairingPayloadJson,
                qrCodeUrl,
                mobilePageUrl,
                mobileConnectUrl,
                false,
                null,
                null,
                null,
                null);
    }

    public PairingInfoResponse(
            String lanIp,
            int port,
            String baseUrl,
            String agentToken,
            boolean authRequired,
            String pairingPayloadJson,
            String qrCodeUrl) {
        this(
                lanIp,
                port,
                baseUrl,
                agentToken,
                authRequired,
                pairingPayloadJson,
                qrCodeUrl,
                baseUrl + "/mobile.html",
                baseUrl + "/mobile.html#token=" + agentToken,
                false,
                null,
                null,
                null,
                null);
    }
}
