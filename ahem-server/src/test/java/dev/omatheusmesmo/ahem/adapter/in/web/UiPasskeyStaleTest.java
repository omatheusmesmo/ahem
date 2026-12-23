package dev.omatheusmesmo.ahem.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.PasskeyRepository;
import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** A passkey of another host name cannot be registered over HTTP, so it is stored directly. */
@QuarkusTest
@TestProfile(UiPasskeyProfile.class)
class UiPasskeyStaleTest {

    @Inject
    PasskeyRepository passkeys;

    @Test
    void namesAPasskeyOfAnotherHostAndStillRemovesIt() {
        TestUser user = TestUsers.create("approver");
        UUID id = UUID.randomUUID();
        Rows.across(() -> passkeys.save(new Passkey(id,
                new PasskeyCredential("credential-" + id, user.id(), id, "key", -7, 0), "Old", "old.example.com",
                Set.of(), Instant.now(), null)));

        String page = PasskeyWebSupport.page(user.signIn());

        assertTrue(page.contains("this passkey no longer works"), page);
        assertTrue(page.contains("/ui/security/passkeys/" + id + "/remove"), page);
    }
}
