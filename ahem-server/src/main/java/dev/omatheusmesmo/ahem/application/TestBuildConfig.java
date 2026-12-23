package dev.omatheusmesmo.ahem.application;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/** The build-time switches of the test-only code. Declared here so that the strict configuration accepts them. */
@ConfigMapping(prefix = "ahem.test")
public interface TestBuildConfig {

    Toggle clockControl();

    Toggle passkeyProbe();

    interface Toggle {

        @WithDefault("false")
        boolean enabled();
    }
}
