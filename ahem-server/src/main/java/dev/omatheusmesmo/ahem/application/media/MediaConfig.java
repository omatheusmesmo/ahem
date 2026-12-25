package dev.omatheusmesmo.ahem.application.media;

import java.time.Duration;

import io.quarkus.runtime.configuration.MemorySize;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.media")
public interface MediaConfig {

    @WithDefault("/data/media")
    String root();

    @WithDefault("/data/media/.uploads")
    String uploadsDir();

    /** How long the URL of an upload ticket is accepted. */
    @WithDefault("PT15M")
    Duration uploadTicketTtl();

    @WithDefault("#FFFFFF")
    String instagramJpegBackground();

    @WithDefault("0.92")
    double instagramJpegQuality();

    /** Uploads, kit imports and variants that would leave less than this free are refused. Zero turns it off. */
    @WithDefault("5G")
    MemorySize minFreeSpace();

    /** How often the free space is compared with the reserve to warn the administrator. */
    @WithDefault("5m")
    Duration spaceCheckInterval();
}
