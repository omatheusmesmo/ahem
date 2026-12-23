package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.ApiKeyRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

@AcrossOwners
@QuarkusTest
class ApiKeyServiceTest {

    @Inject
    ApiKeyService apiKeys;

    @Inject
    ApiKeyRepository repository;

    @Inject
    AppUserService users;

    private UUID owner() {
        return users.bootstrapAdmin().orElseThrow().id();
    }

    @Test
    void onlyTheHashOfAKeyIsStored() {
        CreatedApiKey created = apiKeys.create(owner(), "ci", EnumSet.of(Role.EDITOR));

        ApiKey stored = repository.findByIdAndOwner(created.apiKey().id(), owner()).orElseThrow();

        assertEquals(ApiKeySecret.hash(created.secret()), stored.keyHash());
        assertEquals(created.secret().substring(0, 12), stored.prefix());
        assertFalse(stored.toString().contains(created.secret()));
        assertFalse(created.toString().contains(created.secret()));
    }

    @Test
    void keyGrantsItsRolesAndTheOnesTheyInclude() {
        CreatedApiKey created = apiKeys.create(owner(), "approver", EnumSet.of(Role.APPROVER));

        ApiKey authenticated = apiKeys.authenticate(created.secret()).orElseThrow().key();

        assertEquals(Set.of(Role.APPROVER), authenticated.roles());
        assertEquals(EnumSet.of(Role.READER, Role.EDITOR, Role.APPROVER), authenticated.grantedRoles());
    }

    @Test
    void bootstrapKeyIsIgnoredOnceAnyKeyExists() {
        String late = "ahm_a-second-bootstrap-key-that-comes-too-late";

        assertFalse(apiKeys.registerBootstrapKey(late));

        assertTrue(apiKeys.authenticate(late).isEmpty());
        assertTrue(apiKeys.authenticate(SecurityTestResource.ADMIN_KEY).isPresent());
    }

    @Test
    void weakBootstrapKeyIsRejectedWithoutBeingQuoted() {
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> apiKeys.registerBootstrapKey("hunter2"));

        assertFalse(rejected.getMessage().contains("hunter2"));
    }

    @Test
    void rawKeyNeverReachesTheLog() {
        List<String> logged = new ArrayList<>();
        Handler capture = new Handler() {
            @Override
            public void publish(LogRecord entry) {
                logged.add(entry.getMessage() + " " + Arrays.toString(entry.getParameters()) + " "
                        + entry.getThrown());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger root = Logger.getLogger("");
        root.addHandler(capture);
        String unknown = "ahm_an-unknown-key-that-must-not-be-logged-00";
        String key;
        try {
            key = ApiKeys.secretWith("reader");
            ApiKeys.withKey(key).when().get("/api/v1/info").then().statusCode(200);
            ApiKeys.withKey(key).when().get("/api/v1/api-keys").then().statusCode(403);
            ApiKeys.withKey(unknown).when().get("/api/v1/info").then().statusCode(401);
        } finally {
            root.removeHandler(capture);
        }

        assertFalse(logged.isEmpty(), "the forbidden and unauthorized requests are expected to be logged");
        assertTrue(logged.stream().noneMatch(line -> line.contains(key) || line.contains(unknown)));
    }
}
