package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.scheduler")
public interface SchedulerConfig {

    @WithDefault("5s")
    Duration pollInterval();

    @WithDefault("5")
    int maxAttempts();

    @WithDefault("60")
    int maxWaits();

    @WithDefault("2h")
    Duration maxLateness();

    @WithDefault("2m")
    Duration leaseDuration();

    @WithDefault("5s")
    Duration baseBackoff();

    @WithDefault("10m")
    Duration maxBackoff();

    @WithDefault("8")
    int batchSize();

    @WithDefault("false")
    boolean loopbackPublisherEnabled();
}
