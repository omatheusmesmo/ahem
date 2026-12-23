package dev.omatheusmesmo.ahem.adapter.in.health;

import java.util.ArrayList;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;
import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.media.PublicMediaAddress;
import dev.omatheusmesmo.ahem.application.media.PublicMediaNetworks;
import dev.omatheusmesmo.ahem.application.media.PublicMediaReadiness;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.runtime.StartupEvent;

@Readiness
@ApplicationScoped
public class PublicMediaGatewayHealthCheck implements HealthCheck {

    static final String NAME = "Public media gateway";

    private static final Logger LOG = Logger.getLogger(PublicMediaGatewayHealthCheck.class);

    private final OAuthConfig oauthConfig;
    private final PublicMediaAddress address;

    public PublicMediaGatewayHealthCheck(OAuthConfig oauthConfig, PublicMediaAddress address) {
        this.oauthConfig = oauthConfig;
        this.address = address;
    }

    void onStart(@Observes StartupEvent started) {
        PublicMediaReadiness.warning(enabledGatewayNetworks(), address.baseUrl()).ifPresent(LOG::warn);
    }

    @Override
    public HealthCheckResponse call() {
        List<String> networks = enabledGatewayNetworks();
        boolean https = PublicMediaReadiness.https(address.baseUrl());
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME)
                .withData("networks", String.join(",", networks))
                .withData("https", https)
                .up();
        PublicMediaReadiness.warning(networks, address.baseUrl())
                .ifPresent(warning -> response.withData("warning", warning));
        return response.build();
    }

    private List<String> enabledGatewayNetworks() {
        List<String> names = new ArrayList<>();
        for (Network network : Network.values()) {
            if (PublicMediaNetworks.requiresGateway(network) && NetworkClientSettings.isEnabled(oauthConfig, network)) {
                names.add(NetworkClientSettings.slug(network));
            }
        }
        names.sort(String::compareTo);
        return List.copyOf(names);
    }
}
