package dev.omatheusmesmo.ahem.application.publishing;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.approval")
public interface ApprovalConfig {

    @WithDefault("true")
    boolean required();
}
