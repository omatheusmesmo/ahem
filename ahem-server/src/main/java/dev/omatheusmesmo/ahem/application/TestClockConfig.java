package dev.omatheusmesmo.ahem.application;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.test")
public interface TestClockConfig {

    ClockControl clockControl();

    interface ClockControl {

        @WithDefault("false")
        boolean enabled();
    }
}
