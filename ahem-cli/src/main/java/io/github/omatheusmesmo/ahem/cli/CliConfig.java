package io.github.omatheusmesmo.ahem.cli;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "ahem.cli")
public interface CliConfig {

    String version();
}
