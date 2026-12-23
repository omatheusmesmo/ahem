package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Clock;
import java.util.Optional;
import java.util.function.BiFunction;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitEntry;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitResponse;
import dev.omatheusmesmo.ahem.application.media.ImageTranscodingUnavailableException;
import dev.omatheusmesmo.ahem.application.network.instagram.InstagramNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * What every Instagram publishing step needs before it calls the Graph API: a usable account, the
 * publishing quota, and one mapping from failures to step results.
 */
@ApplicationScoped
class InstagramPublishingGate {

    private static final String QUOTA_FIELDS = "quota_usage,config";

    private final InstagramGraphApiClient graphApi;
    private final InstagramGraphApiResponseHandler errors;
    private final InstagramNetworkConfig config;
    private final CredentialVault vault;
    private final SocialAccountRepository accounts;
    private final Clock clock;

    InstagramPublishingGate(
            @RestClient InstagramGraphApiClient graphApi,
            InstagramGraphApiResponseHandler errors,
            InstagramNetworkConfig config,
            CredentialVault vault,
            SocialAccountRepository accounts,
            Clock clock) {
        this.graphApi = graphApi;
        this.errors = errors;
        this.config = config;
        this.vault = vault;
        this.accounts = accounts;
        this.clock = clock;
    }

    StepResult withAccount(Publication publication, String invalidConfiguration,
            BiFunction<String, Secret, StepResult> action) {
        SocialAccount account = accounts.findById(publication.ownerId(), publication.accountId()).orElse(null);
        if (account == null || account.status() != AccountStatus.ACTIVE || account.externalId() == null
                || account.externalId().isBlank()) {
            return new StepResult.NeedsAttention("Reconnect the Instagram account before publishing");
        }
        Credential credential = vault.read(account.id(), CredentialKind.ACCESS_TOKEN).orElse(null);
        if (credential == null || (credential.expiresAt() != null
                && !clock.instant().isBefore(credential.expiresAt()))) {
            return new StepResult.NeedsAttention("The Instagram access token is missing or expired; reconnect the account");
        }

        try {
            return action.apply(account.externalId(), credential.secret());
        } catch (WebApplicationException failure) {
            return errors.toStepResult(failure);
        } catch (ImageTranscodingUnavailableException unavailable) {
            return new StepResult.NeedsAttention(unavailable.getMessage());
        } catch (DomainException invalid) {
            return new StepResult.Fatal(invalid.getMessage());
        } catch (IllegalArgumentException invalid) {
            return new StepResult.NeedsAttention(invalidConfiguration);
        } catch (IllegalStateException missingState) {
            return new StepResult.NeedsAttention("Instagram publishing configuration or media is unavailable");
        } catch (RuntimeException failure) {
            return new StepResult.Retryable("Instagram Graph API request failed");
        }
    }

    Optional<StepResult> quotaRefusal(String igUserId, Secret accessToken) {
        PublishingLimitResponse response = graphApi.contentPublishingLimit(
                config.apiVersion(), igUserId, QUOTA_FIELDS, accessToken.reveal());
        PublishingLimitEntry entry = response == null || response.data() == null || response.data().isEmpty()
                ? null
                : response.data().getFirst();
        Integer used = entry == null ? null : entry.quotaUsage();
        Integer total = entry == null || entry.config() == null ? null : entry.config().quotaTotal();
        if (used == null || total == null || used < 0 || total < 1) {
            return Optional.of(new StepResult.NeedsAttention("Instagram publishing quota could not be verified"));
        }
        if (used >= total) {
            return Optional.of(new StepResult.NeedsAttention(
                    "Instagram publishing quota is exhausted for the current 24-hour window; retry after it resets"));
        }
        return Optional.empty();
    }
}
