package dev.omatheusmesmo.ahem.adapter.out.proxyassertion;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.resteasy.reactive.client.api.ClientRequestOptions;

import dev.omatheusmesmo.ahem.application.port.ProxyKeySource;

@ApplicationScoped
class RestProxyKeySource implements ProxyKeySource {

    private final ProxyKeysRestClient client;

    RestProxyKeySource(@RestClient ProxyKeysRestClient client) {
        this.client = client;
    }

    @Override
    public List<PublishedKey> fetch(URI location, Duration timeout) {
        ClientRequestOptions options = ClientRequestOptions.builder()
                .readTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS)
                .build();
        ProxyKeysRestClient.KeySet set = client.keys(location, options);
        if (set == null || set.keys() == null) {
            return List.of();
        }
        return set.keys().stream()
                .filter(Objects::nonNull)
                .map(key -> new PublishedKey(key.kid(), key.kty(), key.alg(), key.use(), key.modulus(),
                        key.exponent()))
                .toList();
    }
}
