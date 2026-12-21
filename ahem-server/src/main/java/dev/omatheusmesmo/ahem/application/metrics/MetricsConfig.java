package dev.omatheusmesmo.ahem.application.metrics;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.metrics")
public interface MetricsConfig {

    @WithDefault("48h")
    Duration collectAfter();

    @WithDefault("24h,7d")
    Optional<List<Duration>> extraCheckpoints();

    @WithDefault("15m")
    Duration pollInterval();

    @WithDefault("15m")
    Duration retryBaseBackoff();

    @WithDefault("6h")
    Duration retryMaxBackoff();

    @WithDefault("50")
    int batchSize();

    @WithDefault("24h")
    Duration reconfirmationInterval();
}
