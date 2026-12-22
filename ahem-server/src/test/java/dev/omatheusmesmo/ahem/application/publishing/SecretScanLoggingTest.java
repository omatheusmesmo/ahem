package dev.omatheusmesmo.ahem.application.publishing;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientResponseContext;
import jakarta.ws.rs.core.MultivaluedHashMap;

import org.jboss.logmanager.ExtLogRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.security.ApiKeyService;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.CreatedApiKey;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class SecretScanLoggingTest {

    private static final Instant T0 = Instant.parse("2026-12-20T12:00:00Z");
    private static final String ACCESS_TOKEN = "x-oauth-access-SUPER-SECRET-TOKEN-991";
    private static final String REFRESH_TOKEN = "x-oauth-refresh-SUPER-SECRET-TOKEN-992";
    private static final String SIGNED_MEDIA_TOKEN = "signed-media-SUPER-SECRET-TOKEN-993";
    private static final String TYPED_AS_USERNAME = "password-SUPER-SECRET-TOKEN-994";
    private static final String TYPED_PASSWORD = "password-SUPER-SECRET-TOKEN-995";

    @Inject
    OwnerScope ownerScope;

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationRepository publications;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    ApiKeyService apiKeys;

    @Inject
    AppUserService appUsers;

    @Inject
    FakePublisher fakePublisher;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;
    private UUID apiKeyId;

    @BeforeEach
    void setUp() {
        fakePublisher.reset();
        clock.fix(T0);
        accountId = UUID.randomUUID();
        ownerScope.actingAs(Owners.admin(),
                () -> accounts
                        .save(new SocialAccount(accountId, Owners.admin(), Network.X, "ext-" + accountId, "@sec-" + accountId,
                                "Secret Scan Account", AccountStatus.ACTIVE, T0, T0)));
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        fakePublisher.reset();
        if (apiKeyId != null) {
            ownerScope.acrossOwners(() -> {
                apiKeys.revoke(appUsers.bootstrapAdmin().orElseThrow().id(), apiKeyId);
                return null;
            });
        }
        if (accountId != null) {
            ownerScope.actingAs(Owners.admin(), () -> {
                QuarkusTransaction.requiringNew().run(() -> {
                    entityManager.createNativeQuery("delete from credential where account_id = :accountId")
                            .setParameter("accountId", accountId).executeUpdate();
                    entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                            .setParameter("accountId", accountId).executeUpdate();
                    entityManager.createNativeQuery("delete from social_account where id = :accountId")
                            .setParameter("accountId", accountId).executeUpdate();
                });
                return null;
            });
        }
    }

    @Test
    void fullPublicationAndOutboundDebugLogsNeverLeakSecrets() {
        CapturingHandler handler = new CapturingHandler();
        Logger root = Logger.getLogger("");
        Logger outboundLogger = Logger.getLogger(OutboundRequestLoggingFilter.class.getName());
        Level previousOutboundLevel = outboundLogger.getLevel();
        outboundLogger.setLevel(Level.FINE);
        root.addHandler(handler);

        try {
            CreatedApiKey createdKey = ownerScope
                    .acrossOwners(() -> apiKeys.create(appUsers.bootstrapAdmin().orElseThrow().id(),
                            "secret-scan-" + UUID.randomUUID(), Set.of(Role.EDITOR)));
            apiKeyId = createdKey.apiKey().id();
            String rawApiKey = createdKey.secret();

            ownerScope.actingAs(Owners.admin(), () -> {
                vault.store(accountId, CredentialKind.ACCESS_TOKEN, Secret.of(ACCESS_TOKEN), T0.plusSeconds(3600));
                return null;
            });
            ownerScope.actingAs(Owners.admin(), () -> {
                vault.store(accountId, CredentialKind.REFRESH_TOKEN, Secret.of(REFRESH_TOKEN), T0.plusSeconds(7200));
                return null;
            });

            UUID pubId = UUID.randomUUID();
            Publication pub = Publication.draft(pubId, Owners.admin(), null, accountId, PublicationFormat.X_THREAD, false,
                    List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Hello secret scan")), T0)
                    .scheduledFor(T0, T0)
                    .transitionTo(PublicationStatus.SCHEDULED, T0)
                    .transitionTo(PublicationStatus.APPROVED, T0);
            ownerScope.actingAs(Owners.admin(), () -> publications.save(pub));

            assertEquals(1, dispatcher.dispatchDue());
            assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());

            invokeOutboundFilterWithSecrets(ACCESS_TOKEN, SIGNED_MEDIA_TOKEN);
            String auditedKey = ApiKeys.create("reader").path("key");
            given().redirects().follow(false)
                    .formParam("j_username", TYPED_AS_USERNAME)
                    .formParam("j_password", TYPED_PASSWORD)
                    .when().post("/ui/j_security_check")
                    .then()
                    .statusCode(302);

            List<String> lines = handler.messages();
            assertFalse(lines.isEmpty());
            assertTrue(lines.stream().anyMatch(line -> line.contains("Outbound HTTP GET host=graph.example.test")));
            assertTrue(lines.stream().anyMatch(line -> line.contains("durationMs=")));

            assertTrue(lines.contains("API_KEY_CREATED"), "Audit log lines are part of the scan");
            assertTrue(lines.contains("LOGIN_FAILED"));

            for (String secret : List.of(ACCESS_TOKEN, REFRESH_TOKEN, SIGNED_MEDIA_TOKEN, rawApiKey, auditedKey,
                    SecurityTestResource.ADMIN_KEY, TYPED_AS_USERNAME, TYPED_PASSWORD)) {
                assertFalse(lines.stream().anyMatch(line -> line.contains(secret)),
                        "Captured logs leaked a known secret value");
            }
        } finally {
            root.removeHandler(handler);
            outboundLogger.setLevel(previousOutboundLevel);
        }
    }

    private void invokeOutboundFilterWithSecrets(String accessToken, String mediaToken) {
        OutboundRequestLoggingFilter filter = new OutboundRequestLoggingFilter();
        MultivaluedHashMap<String, Object> headers = new MultivaluedHashMap<>();
        headers.putSingle("Authorization", "Bearer " + accessToken);

        ClientRequestContext req = mock(ClientRequestContext.class);
        when(req.getMethod()).thenReturn("GET");
        when(req.getUri()).thenReturn(
                URI.create("https://graph.example.test/public/media/" + mediaToken + "/photo.jpg?access_token="
                        + accessToken));
        when(req.getHeaders()).thenReturn(headers);
        when(req.getProperty(OutboundRequestLoggingFilter.class.getName() + ".startNanos"))
                .thenReturn(System.nanoTime() - 5_000_000L);

        ClientResponseContext res = mock(ClientResponseContext.class);
        when(res.getStatus()).thenReturn(200);

        filter.filter(req);
        filter.filter(req, res);
    }

    private static final class CapturingHandler extends Handler {

        private final List<String> records = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void publish(LogRecord record) {
            if (record instanceof ExtLogRecord extended) {
                records.addAll(extended.getMdcCopy().values());
            }
            if (record.getMessage() != null) {
                records.add(record.getMessage());
            }
            if (record.getParameters() != null) {
                for (Object param : record.getParameters()) {
                    if (param != null) {
                        records.add(param.toString());
                    }
                }
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        List<String> messages() {
            synchronized (records) {
                return List.copyOf(records);
            }
        }
    }
}
