package dev.omatheusmesmo.ahem.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Two users who connected the same account of a network hold two rows. What protects the account at the network
 * counts both, and disconnecting touches only one.
 */
@AcrossOwners
@QuarkusTest
class AccountChannelTest {

    @Inject
    SocialAccountRepository accounts;

    @Inject
    AccountService accountService;

    @Inject
    YouTubeQuotaRepository quota;

    @Inject
    CredentialVault vault;

    @Inject
    PublicationRepository publications;

    @Inject
    PublicationClaimRepository claims;

    @Test
    void theQuotaOfAChannelIsSharedAndDisconnectingLeavesTheOtherUser() {
        String channel = "UC_shared_" + UUID.randomUUID();
        UUID other = TestUsers.create("approver").id();
        SocialAccount first = connect(Owners.admin(), channel);
        SocialAccount second = connect(other, channel);
        LocalDate day = LocalDate.of(2031, 3, 1);

        quota.recordUsage(first.id(), day, YouTubeQuotaBucket.UPLOADS, 2, Instant.now());
        quota.recordUsage(second.id(), day, YouTubeQuotaBucket.UPLOADS, 1, Instant.now());

        assertEquals(3, quota.usageForAcrossOwners(first.id(), day, YouTubeQuotaBucket.UPLOADS));
        assertEquals(3, quota.usageForAcrossOwners(second.id(), day, YouTubeQuotaBucket.UPLOADS));

        assertTrue(accountService.delete(other, second.id()));
        assertTrue(accounts.findById(Owners.admin(), first.id()).isPresent());
        assertEquals(2, quota.usageForAcrossOwners(first.id(), day, YouTubeQuotaBucket.UPLOADS));
    }

    @Test
    void disconnectingAnAccountWithPublicationsPurgesItAndKeepsTheHistoryCounted() {
        String channel = "x-history-" + UUID.randomUUID();
        UUID owner = TestUsers.create("approver").id();
        SocialAccount account = connect(owner, Network.X, channel);
        vault.store(account.id(), CredentialKind.ACCESS_TOKEN, Secret.of("made-up-access"), null);
        Instant now = Instant.now();
        UUID publicationId = UUID.randomUUID();
        Publication published = Publication
                .draft(publicationId, owner, null, account.id(), PublicationFormat.X_THREAD, false,
                        List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Body")), now)
                .scheduledFor(now, now)
                .transitionTo(PublicationStatus.SCHEDULED, now)
                .transitionTo(PublicationStatus.APPROVED, now)
                .transitionTo(PublicationStatus.PUBLISHING, now)
                .transitionTo(PublicationStatus.PUBLISHED, now);
        publications.save(published);

        assertTrue(accountService.delete(owner, account.id()));

        assertFalse(accounts.findById(owner, account.id()).isPresent());
        assertFalse(accounts.findByIdAcrossOwners(account.id()).isPresent());
        assertTrue(accounts.list(owner, PageRequest.first(10)).isEmpty());
        assertTrue(vault.read(account.id(), CredentialKind.ACCESS_TOKEN).isEmpty());
        assertTrue(publications.findByIdAcrossOwners(publicationId).isPresent());
        assertFalse(accountService.delete(owner, account.id()));

        SocialAccount again = connect(owner, Network.X, channel);
        assertEquals(1, claims.countPublishedOnAccountAcrossOwners(again.id(), now.minusSeconds(60)));
    }

    @Test
    void reconnectingAChannelKeepsTheQuotaItAlreadyUsed() {
        String channel = "UC_again_" + UUID.randomUUID();
        UUID owner = TestUsers.create("approver").id();
        SocialAccount account = connect(owner, channel);
        publish(owner, account.id(), PublicationFormat.YOUTUBE_SHORT);
        LocalDate day = LocalDate.of(2031, 4, 1);
        quota.recordUsage(account.id(), day, YouTubeQuotaBucket.UPLOADS, 4, Instant.now());

        assertTrue(accountService.delete(owner, account.id()));

        assertEquals(4, quota.usageForAcrossOwners(connect(owner, channel).id(), day, YouTubeQuotaBucket.UPLOADS));
    }

    @Test
    void disconnectingLinkedInForgetsThePublicationAtTheNetworkAndStoresNoLateToken() {
        UUID owner = TestUsers.create("approver").id();
        SocialAccount account = connect(owner, Network.LINKEDIN, "urn:li:person:" + UUID.randomUUID());
        UUID publicationId = publish(owner, account.id(), PublicationFormat.LINKEDIN_DOCUMENT);

        assertTrue(accountService.delete(owner, account.id()));

        Publication kept = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertNull(kept.externalId());
        assertNull(kept.permalink());
        accountService.storeRefreshedTokens(account.id(),
                new OAuthTokens(Secret.of("made-up-late-access"), null, null, null));
        assertTrue(vault.read(account.id(), CredentialKind.ACCESS_TOKEN).isEmpty());
    }

    private UUID publish(UUID owner, UUID accountId, PublicationFormat format) {
        Instant now = Instant.now();
        UUID publicationId = UUID.randomUUID();
        publications.save(Publication
                .draft(publicationId, owner, null, accountId, format, false,
                        List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Body")), now)
                .scheduledFor(now, now)
                .transitionTo(PublicationStatus.SCHEDULED, now)
                .transitionTo(PublicationStatus.APPROVED, now)
                .transitionTo(PublicationStatus.PUBLISHING, now)
                .published("urn:li:share:" + publicationId, "https://example.test/" + publicationId, now));
        return publicationId;
    }

    private SocialAccount connect(UUID owner, String channel) {
        return connect(owner, Network.YOUTUBE, channel);
    }

    private SocialAccount connect(UUID owner, Network network, String channel) {
        Instant now = Instant.now();
        return accounts.save(new SocialAccount(UUID.randomUUID(), owner, network, channel, "@shared",
                "Shared", AccountStatus.ACTIVE, now, now));
    }
}
