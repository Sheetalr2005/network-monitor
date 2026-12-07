package com.telemetry.networkmonitor.exception;

/**
 * Thrown when an incoming telemetry ingestion request exceeds the maximum allowed payload size.
 */
public class PayloadTooLargeException extends RuntimeException {

    public PayloadTooLargeException(String message) {
        super(message);
    }
}
