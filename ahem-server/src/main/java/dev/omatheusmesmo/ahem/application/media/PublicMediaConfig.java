package dev.omatheusmesmo.ahem.application.media;

import java.time.Duration;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.public-media")
public interface PublicMediaConfig {

    /**
     * HMAC key for public media URLs ({@code AHEM_PUBLIC_MEDIA_SIGNING_KEY}). Required outside dev
     * and test. A long random string, for example the output of {@code openssl rand -base64 32}.
     */
    Optional<String> signingKey();

    @WithDefault("PT15M")
    Duration ttl();
}
