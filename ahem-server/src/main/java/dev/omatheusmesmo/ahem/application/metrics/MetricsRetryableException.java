package dev.omatheusmesmo.ahem.application.metrics;

import java.time.Duration;

public class MetricsRetryableException extends RuntimeException {

    private final Duration retryAfter;

    public MetricsRetryableException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
