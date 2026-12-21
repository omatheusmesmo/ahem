package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.OAuthClientRepository;
import dev.omatheusmesmo.ahem.domain.OAuthClient;

@ApplicationScoped
class OAuthClientRepositoryAdapter implements OAuthClientRepository {

    private static final String SEPARATOR = "\n";

    private final PanacheOAuthClientRepository clients;

    OAuthClientRepositoryAdapter(PanacheOAuthClientRepository clients) {
        this.clients = clients;
    }

    @Override
    @Transactional
    public OAuthClient save(OAuthClient client) {
        OAuthClientEntity entity = clients.findById(client.id());
        if (entity == null) {
            entity = new OAuthClientEntity();
            entity.id = client.id();
            entity.createdAt = client.createdAt();
        }
        entity.clientName = client.clientName();
        entity.redirectUris = String.join(SEPARATOR, client.redirectUris());
        entity.tokenEndpointAuthMethod = client.tokenEndpointAuthMethod();
        clients.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<OAuthClient> findById(String id) {
        return clients.findByIdOptional(id).map(OAuthClientRepositoryAdapter::toDomain);
    }

    private static OAuthClient toDomain(OAuthClientEntity entity) {
        List<String> uris = Arrays.stream(entity.redirectUris.split(SEPARATOR))
                .filter(uri -> !uri.isBlank())
                .toList();
        return new OAuthClient(entity.id, entity.clientName, uris, entity.tokenEndpointAuthMethod, entity.createdAt);
    }
}
