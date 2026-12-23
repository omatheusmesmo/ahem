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

    /** How long an invitation stays listed after it expired, whether it was used, revoked or not. */
    @WithDefault("P30D")
    Duration invitations();

    /** How long media stays after the last publication that used it ended. {@code 0} keeps it for good. */
    @WithDefault("P7D")
    Duration mediaPublished();

    /** How long media that nothing uses stays after its last upload. {@code 0} keeps it for good. */
    @WithDefault("P30D")
    Duration mediaUnused();
}
