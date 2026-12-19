package dev.omatheusmesmo.ahem.application.media;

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
}
