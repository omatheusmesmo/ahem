package dev.omatheusmesmo.ahem.application.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AccountLogTest {

    private static final Instant EXPIRY = Instant.parse("2030-01-01T00:00:00Z");

    @Inject
    AccountService accounts;

    @Inject
    OwnerScope scope;

    @Test
    void lifeOfAConnectionIsLoggedWithoutTokensOrNames() {
        String suffix = UUID.randomUUID().toString();
        UUID owner = TestUsers.create("approver").id();
        CapturedLog log = CapturedLog.open();
        try {
            SocialAccount account = scope.actingAs(owner, () -> {
                SocialAccount connected = accounts.upsertConnectedAccount(owner, null, Network.X,
                        new OAuthIdentity("ext-" + suffix, "@handle-" + suffix, "Name " + suffix), tokens("first-" + suffix));
                accounts.storeRefreshedTokens(connected.id(), tokens("second-" + suffix));
                accounts.markNeedsReauth(connected.id());
                accounts.markNeedsReauth(connected.id());
                accounts.delete(owner, connected.id());
                return connected;
            });

            for (String event : List.of("account.connected", "account.refreshed", "account.needs_reauth",
                    "account.disconnected")) {
                List<CapturedLog.Line> lines = log.events(event, "accountId", account.id());
                assertEquals(1, lines.size(), event);
                assertEquals("X", lines.getFirst().get("network"), event);
                assertEquals(owner.toString(), lines.getFirst().get("ownerId"), event);
            }
            assertEquals(1, log.events("vault.deleted", "accountId", account.id()).size());
            assertEquals(4, log.events("vault.stored", "accountId", account.id()).size());
            assertEquals("WARN", log.events("account.needs_reauth", "accountId", account.id()).getFirst().level());
            assertFalse(log.text().contains(suffix), log.text());
        } finally {
            log.close();
        }
    }

    private static OAuthTokens tokens(String value) {
        return new OAuthTokens(Secret.of("access-" + value), EXPIRY, Secret.of("refresh-" + value), EXPIRY, null);
    }
}
