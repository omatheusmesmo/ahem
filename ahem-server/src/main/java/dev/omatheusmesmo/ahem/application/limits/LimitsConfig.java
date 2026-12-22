package dev.omatheusmesmo.ahem.application.limits;

import io.quarkus.runtime.configuration.MemorySize;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * What every user may use unless the administrator sets something else for them, and the most the administrator can
 * set.
 */
@ConfigMapping(prefix = "ahem.limits")
public interface LimitsConfig {

    @WithDefault("20G")
    MemorySize mediaBytes();

    @WithDefault("200G")
    MemorySize maxMediaBytes();

    @WithDefault("10")
    int accounts();

    @WithDefault("100")
    int maxAccounts();

    @WithDefault("50")
    int publicationsPerDay();

    @WithDefault("500")
    int maxPublicationsPerDay();
}
