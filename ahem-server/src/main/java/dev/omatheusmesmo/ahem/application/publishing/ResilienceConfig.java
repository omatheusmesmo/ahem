package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.resilience")
public interface ResilienceConfig {

    @WithDefault("PT60S")
    Duration timeout();

    @WithDefault("PT180S")
    Duration uploadTimeout();

    @WithDefault("6")
    int circuitBreakerRequestVolumeThreshold();

    @WithDefault("0.5")
    double circuitBreakerFailureRatio();

    @WithDefault("PT30S")
    Duration circuitBreakerDelay();

    @WithDefault("2")
    int circuitBreakerSuccessThreshold();

    @WithDefault("PT15S")
    Duration shutdownTimeout();
}
