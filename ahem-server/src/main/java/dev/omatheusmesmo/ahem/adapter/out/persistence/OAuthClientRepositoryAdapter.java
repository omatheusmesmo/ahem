package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.OAuthClientRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.OAuthClient;

@ApplicationScoped
class OAuthClientRepositoryAdapter implements OAuthClientRepository {

    private static final String SEPARATOR = "\n";

    private static final String REGISTRATION_LOCK = "select 1 from (select pg_advisory_xact_lock(hashtext('ahem.oauth-client-registration'))) as locked";
    private static final String COUNT_WITHOUT_GRANT = """
            select count(*) from oauth_client c
            where not exists (select 1 from oauth_grant g where g.client_id = c.id)
            """;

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

    @AcrossOwners
    @Override
    @Transactional
    public long lockAndCountWithoutGrant() {
        EntityManager entityManager = clients.getEntityManager();
        entityManager.createNativeQuery(REGISTRATION_LOCK).getSingleResult();
        return ((Number) entityManager.createNativeQuery(COUNT_WITHOUT_GRANT).getSingleResult()).longValue();
    }

    private static OAuthClient toDomain(OAuthClientEntity entity) {
        List<String> uris = Arrays.stream(entity.redirectUris.split(SEPARATOR))
                .filter(uri -> !uri.isBlank())
                .toList();
        return new OAuthClient(entity.id, entity.clientName, uris, entity.tokenEndpointAuthMethod, entity.createdAt);
    }
}
