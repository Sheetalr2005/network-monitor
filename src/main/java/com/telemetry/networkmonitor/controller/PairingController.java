package com.telemetry.networkmonitor.controller;

import com.telemetry.networkmonitor.dto.PairingInfoResponse;
import com.telemetry.networkmonitor.service.PairingService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

/**
 * Exposes local-network pairing metadata and QR code images so phones on the same Wi-Fi
 * can connect without manual IP guesswork.
 */
@RestController
@RequestMapping("/api/pairing")
public class PairingController {

    private final PairingService pairingService;

    public PairingController(PairingService pairingService) {
        this.pairingService = Objects.requireNonNull(pairingService, "PairingService must not be null");
    }

    @GetMapping("/info")
    public ResponseEntity<PairingInfoResponse> getPairingInfo() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(pairingService.getPairingInfo());
    }

    @GetMapping(value = "/qr", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> getPairingQrCode() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.IMAGE_PNG)
                .body(pairingService.generatePairingQrPng());
    }
}
