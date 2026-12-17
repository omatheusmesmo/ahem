package dev.omatheusmesmo.ahem.application.publishing;

import java.util.Locale;
import java.util.Map;

import dev.omatheusmesmo.ahem.domain.Network;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.publishing")
public interface PublishingCapsConfig {

    @WithDefault("10")
    int dailyCapPerAccount();

    Map<String, Integer> networkDailyCaps();

    default int capFor(Network network) {
        Integer override = networkDailyCaps().get(network.name().toLowerCase(Locale.ROOT));
        return override != null ? override : dailyCapPerAccount();
    }
}
