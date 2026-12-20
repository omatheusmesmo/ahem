package dev.omatheusmesmo.ahem.application.notify;

import java.time.Duration;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.notify")
public interface NotifyConfig {

    Optional<String> webhookUrl();

    Optional<String> webhookSecret();

    @WithDefault("PT5S")
    Duration webhookTimeout();
}
