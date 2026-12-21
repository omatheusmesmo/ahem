package dev.omatheusmesmo.ahem.application.security;

import io.quarkus.runtime.configuration.MemorySize;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Body size for every route except {@code POST /api/v1/media}, which keeps the large Quarkus limit and streams
 * its uploads to disk.
 */
@ConfigMapping(prefix = "ahem.request")
public interface RequestLimitsConfig {

    @WithDefault("1M")
    MemorySize maxBodySize();
}
