package dev.omatheusmesmo.ahem.application.media;

import io.quarkus.runtime.configuration.MemorySize;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.media")
public interface MediaConfig {

    @WithDefault("/data/media")
    String root();

    @WithDefault("/data/media/.uploads")
    String uploadsDir();

    @WithDefault("#FFFFFF")
    String instagramJpegBackground();

    @WithDefault("0.92")
    double instagramJpegQuality();

    /** Uploads, kit imports and variants that would leave less than this free are refused. Zero turns it off. */
    @WithDefault("5G")
    MemorySize minFreeSpace();
}
