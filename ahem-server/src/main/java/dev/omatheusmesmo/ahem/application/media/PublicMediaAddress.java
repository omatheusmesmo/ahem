package dev.omatheusmesmo.ahem.application.media;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;

/**
 * The origin that networks download media from: {@code ahem.public-media.base-url}, or the address users
 * reach Ahem at when it is unset.
 */
@ApplicationScoped
public class PublicMediaAddress {

    private final PublicMediaConfig media;
    private final OAuthConfig oauth;

    PublicMediaAddress(PublicMediaConfig media, OAuthConfig oauth) {
        this.media = media;
        this.oauth = oauth;
    }

    /** Without a trailing slash; empty when neither address is set. */
    public String baseUrl() {
        String base = media.baseUrl().filter(value -> !value.isBlank()).orElse(oauth.publicBaseUrl()).strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }
}
