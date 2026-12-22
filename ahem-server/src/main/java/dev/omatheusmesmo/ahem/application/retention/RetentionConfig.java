package dev.omatheusmesmo.ahem.application.retention;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.retention")
public interface RetentionConfig {

    @WithDefault("1h")
    Duration interval();

    @WithDefault("500")
    int batchSize();

    @WithDefault("P180D")
    Duration auditEvents();

    @WithDefault("PT24H")
    Duration unusedClientAge();

    @WithDefault("P1D")
    Duration expiredGrace();

    @WithDefault("P30D")
    Duration revokedGrants();

    @WithDefault("500")
    int maxUnusedClients();
}
