package dev.omatheusmesmo.ahem.application;

import java.time.Instant;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "ahem.info")
public interface InfoConfig {

    String name();

    String version();

    Instant buildTime();

    String commit();

    String sourceUrl();

    /**
     * The address of the documentation site, without a trailing slash. Pages of the web UI link to its guides.
     */
    String docsUrl();
}
