package dev.omatheusmesmo.ahem.application.kits;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.kits")
public interface KitsConfig {

    @WithDefault("/data/kits")
    String root();
}
