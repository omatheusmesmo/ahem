package dev.omatheusmesmo.ahem.cli;

import java.nio.file.Path;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "ahem.cli")
public interface CliConfig {

    String version();

    String commit();

    String sourceUrl();

    String server();

    Optional<Path> configFile();

    Optional<Path> historyFile();
}
