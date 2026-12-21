package dev.omatheusmesmo.ahem.application.task;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.agenda")
public interface AgendaConfig {

    @WithDefault("pt")
    String defaultLang();
}
