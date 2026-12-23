package dev.omatheusmesmo.ahem.application.oauth;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.runtime.StartupEvent;

/**
 * Refuses to start with a shared app for a network whose terms do not allow one (ADR 0005).
 */
@ApplicationScoped
public class SharedAppGuard {

    private static final List<Network> OWN_APP_ONLY = List.of(Network.X, Network.YOUTUBE);

    void verify(@Observes StartupEvent event, OAuthConfig config) {
        check(config);
    }

    static void check(OAuthConfig config) {
        for (Network network : OWN_APP_ONLY) {
            if (NetworkClientSettings.isSharedAppEnabled(config, network)) {
                throw new IllegalStateException("ahem.networks." + NetworkClientSettings.slug(network)
                        + ".shared-app.enabled cannot be true: every user brings their own app for this network");
            }
        }
    }
}
