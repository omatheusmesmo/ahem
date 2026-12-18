package dev.omatheusmesmo.ahem.application.network.linkedin;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.networks.linkedin")
public interface LinkedInNetworkConfig {

    @WithDefault("202611")
    String apiVersion();

    @WithDefault("openid profile w_member_social")
    String scopes();
}
