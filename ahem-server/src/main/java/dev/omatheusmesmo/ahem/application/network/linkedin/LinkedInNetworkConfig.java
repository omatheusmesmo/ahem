package dev.omatheusmesmo.ahem.application.network.linkedin;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.networks.linkedin")
public interface LinkedInNetworkConfig {

    @WithDefault("202611")
    String apiVersion();

    @WithDefault("openid profile w_member_social")
    String scopes();

    AnalyticsConfig analytics();

    default boolean hasAnalyticsCredentials() {
        return analytics() != null
                && analytics().clientId().filter(value -> !value.isBlank()).isPresent()
                && analytics().clientSecret().filter(value -> !value.isBlank()).isPresent();
    }

    interface AnalyticsConfig {

        Optional<String> clientId();

        Optional<String> clientSecret();
    }
}
