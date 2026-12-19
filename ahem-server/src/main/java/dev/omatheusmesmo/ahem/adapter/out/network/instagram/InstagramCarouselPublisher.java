package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselStepAction.Kind;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.ContainerStatusResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaContainerResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaDetailsResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitEntry;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMedia;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMediaResponse;
import dev.omatheusmesmo.ahem.application.media.ImageTranscodingUnavailableException;
import dev.omatheusmesmo.ahem.application.media.MediaVariantService;
import dev.omatheusmesmo.ahem.application.network.instagram.InstagramNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@ApplicationScoped
@Priority(0)
public class InstagramCarouselPublisher implements PublisherPort {

    private static final String QUOTA_FIELDS = "quota_usage,config";
    private static final String CONTAINER_STATUS_FIELDS = "status_code";
    private static final String RECENT_MEDIA_FIELDS = "id,caption,timestamp";
    private static final String PERMALINK_FIELDS = "permalink";
    private static final String CAROUSEL_MEDIA_TYPE = "CAROUSEL";
    private static final int RECENT_MEDIA_LIMIT = 100;
    private static final int MAX_SLIDES = 10;
    private static final int MAX_CONTAINER_REBUILDS = 2;
    private static final Duration MEDIA_URL_TTL = Duration.ofHours(25);
    private static final Duration CONTAINER_POLL_INTERVAL = Duration.ofSeconds(2);
    private static final Duration CONTAINER_RESUME_AGE = Duration.ofHours(23);
    private static final Duration RECENT_MEDIA_LOOKBACK = Duration.ofMinutes(5);
    private static final Duration RECENT_MEDIA_LOOKAHEAD = Duration.ofMinutes(5);

    private final InstagramGraphApiClient graphApi;
    private final InstagramGraphApiResponseHandler errors;
    private final InstagramNetworkConfig config;
    private final CredentialVault vault;
    private final SocialAccountRepository accounts;
    private final MediaVariantService variants;
    private final PublicMediaLinks publicMediaLinks;
    private final Clock clock;

    InstagramCarouselPublisher(
            @RestClient InstagramGraphApiClient graphApi,
            InstagramGraphApiResponseHandler errors,
            InstagramNetworkConfig config,
            CredentialVault vault,
            SocialAccountRepository accounts,
            MediaVariantService variants,
            PublicMediaLinks publicMediaLinks,
            Clock clock) {
        this.graphApi = graphApi;
        this.errors = errors;
        this.config = config;
        this.vault = vault;
        this.accounts = accounts;
        this.variants = variants;
        this.publicMediaLinks = publicMediaLinks;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.INSTAGRAM;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.INSTAGRAM_CAROUSEL);
    }

    @Override
    public List<String> plan(Publication publication) {
        return List.of(action(Kind.CHECK_QUOTA, 0));
    }

    @Override
    public StepResult execute(StepContext context) {
        Optional<InstagramCarouselStepAction> parsed = InstagramCarouselStepAction.parse(context.step().action());
        if (parsed.isEmpty()) {
            return new StepResult.Fatal("Unknown Instagram carousel step");
        }
        Publication publication = context.publication();
        if (publication.network() != Network.INSTAGRAM || publication.format() != PublicationFormat.INSTAGRAM_CAROUSEL) {
            return new StepResult.Fatal("Instagram carousel publisher received an incompatible publication");
        }

        SocialAccount account = accounts.findById(publication.accountId()).orElse(null);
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
            return executeAction(context, parsed.get(), account.externalId(), credential.secret());
        } catch (WebApplicationException failure) {
            return errors.toStepResult(failure);
        } catch (ImageTranscodingUnavailableException unavailable) {
            return new StepResult.NeedsAttention(unavailable.getMessage());
        } catch (DomainException invalid) {
            return new StepResult.Fatal(invalid.getMessage());
        } catch (IllegalArgumentException invalidConfiguration) {
            return new StepResult.NeedsAttention("Instagram public media configuration is invalid");
        } catch (IllegalStateException missingState) {
            return new StepResult.NeedsAttention("Instagram publishing configuration or media is unavailable");
        } catch (RuntimeException failure) {
            return new StepResult.Retryable("Instagram Graph API request failed");
        }
    }

    private StepResult executeAction(StepContext context, InstagramCarouselStepAction action, String igUserId,
            Secret accessToken) {
        return switch (action.kind()) {
            case CHECK_QUOTA -> checkQuota(context.publication(), action, igUserId, accessToken);
            case CREATE_CHILD -> createChild(context.publication(), action, igUserId, accessToken);
            case POLL_CHILD, POLL_SINGLE, POLL_CAROUSEL -> pollContainer(context, action, igUserId, accessToken);
            case CREATE_SINGLE -> createSingle(context.publication(), action, igUserId, accessToken);
            case CREATE_CAROUSEL -> createCarousel(context, action, igUserId, accessToken);
            case PUBLISH_SINGLE, PUBLISH_CAROUSEL -> publish(context, action, igUserId, accessToken);
            case PERMALINK -> permalink(context.publication(), accessToken);
        };
    }

    private StepResult checkQuota(Publication publication, InstagramCarouselStepAction action, String igUserId,
            Secret accessToken) {
        if (publication.items().size() != 1) {
            return new StepResult.Fatal("An Instagram image publication must contain one content item");
        }
        List<PublicationItemMedia> slides = slides(publication);
        if (slides.isEmpty() || slides.size() > MAX_SLIDES) {
            return new StepResult.Fatal("An Instagram image publication must contain one to ten images");
        }

        PublishingLimitResponse response = graphApi.contentPublishingLimit(
                config.apiVersion(), igUserId, QUOTA_FIELDS, accessToken.reveal());
        PublishingLimitEntry entry = response == null || response.data() == null || response.data().isEmpty()
                ? null
                : response.data().getFirst();
        Integer used = entry == null ? null : entry.quotaUsage();
        Integer total = entry == null || entry.config() == null ? null : entry.config().quotaTotal();
        if (used == null || total == null || used < 0 || total < 1) {
            return new StepResult.NeedsAttention("Instagram publishing quota could not be verified");
        }
        if (used >= total) {
            return new StepResult.NeedsAttention("Instagram publishing quota is exhausted for the current 24-hour window");
        }

        Kind next = slides.size() == 1 ? Kind.CREATE_SINGLE : Kind.CREATE_CHILD;
        String nextAction = next == Kind.CREATE_SINGLE
                ? action(next, action.cycle())
                : action(next, action.cycle(), 0);
        return StepResult.Done.appendSteps(null, "QUOTA_AVAILABLE", List.of(nextAction));
    }

    private StepResult createChild(Publication publication, InstagramCarouselStepAction action, String igUserId,
            Secret accessToken) {
        List<PublicationItemMedia> slides = slides(publication);
        if (action.slidePosition() >= slides.size()) {
            return new StepResult.Fatal("Instagram carousel slide position is invalid");
        }
        UUID assetId = slides.get(action.slidePosition()).mediaAssetId();
        String imageUrl = publicImageUrl(assetId, publication.id());
        MediaContainerResponse response = publication.aiGenerated()
                ? graphApi.createAiCarouselChild(config.apiVersion(), igUserId, imageUrl, true, true,
                        accessToken.reveal())
                : graphApi.createCarouselChild(config.apiVersion(), igUserId, imageUrl, true, accessToken.reveal());
        return created(response, action(Kind.POLL_CHILD, action.cycle(), action.slidePosition()));
    }

    private StepResult createSingle(Publication publication, InstagramCarouselStepAction action, String igUserId,
            Secret accessToken) {
        List<PublicationItemMedia> slides = slides(publication);
        if (slides.size() != 1) {
            return new StepResult.Fatal("An Instagram single-image post must contain exactly one image");
        }
        String imageUrl = publicImageUrl(slides.getFirst().mediaAssetId(), publication.id());
        String caption = publication.items().getFirst().text();
        MediaContainerResponse response = publication.aiGenerated()
                ? graphApi.createAiSingleImage(config.apiVersion(), igUserId, imageUrl, caption, true,
                        accessToken.reveal())
                : graphApi.createSingleImage(config.apiVersion(), igUserId, imageUrl, caption, accessToken.reveal());
        return created(response, action(Kind.POLL_SINGLE, action.cycle()));
    }

    private StepResult createCarousel(StepContext context, InstagramCarouselStepAction action, String igUserId,
            Secret accessToken) {
        Publication publication = context.publication();
        List<PublicationItemMedia> slides = slides(publication);
        if (slides.size() < 2 || slides.size() > MAX_SLIDES) {
            return new StepResult.Fatal("An Instagram carousel must contain two to ten images");
        }
        List<String> children = new ArrayList<>(slides.size());
        for (int position = 0; position < slides.size(); position++) {
            String childId = completedRef(context,
                    action(Kind.CREATE_CHILD, action.cycle(), position));
            if (childId == null) {
                return new StepResult.Fatal("An Instagram carousel child container is missing");
            }
            children.add(childId);
        }
        String caption = publication.items().getFirst().text();
        String joinedChildren = String.join(",", children);
        MediaContainerResponse response = publication.aiGenerated()
                ? graphApi.createAiCarousel(config.apiVersion(), igUserId, CAROUSEL_MEDIA_TYPE, joinedChildren,
                        caption, true, accessToken.reveal())
                : graphApi.createCarousel(config.apiVersion(), igUserId, CAROUSEL_MEDIA_TYPE, joinedChildren,
                        caption, accessToken.reveal());
        return created(response, action(Kind.POLL_CAROUSEL, action.cycle()));
    }

    private StepResult pollContainer(StepContext context, InstagramCarouselStepAction action, String igUserId,
            Secret accessToken) {
        Kind createKind = switch (action.kind()) {
            case POLL_CHILD -> Kind.CREATE_CHILD;
            case POLL_SINGLE -> Kind.CREATE_SINGLE;
            case POLL_CAROUSEL -> Kind.CREATE_CAROUSEL;
            default -> throw new IllegalStateException("Unsupported Instagram container polling action");
        };
        String createAction = createKind.needsSlidePosition()
                ? action(createKind, action.cycle(), action.slidePosition())
                : action(createKind, action.cycle());
        PublicationStep creationStep = completedStep(context, createAction);
        if (creationStep == null || creationStep.externalRef() == null) {
            return new StepResult.Fatal("An Instagram media container reference is missing");
        }
        String containerId = creationStep.externalRef();
        ContainerStatusResponse response = graphApi.containerStatus(
                config.apiVersion(), containerId, CONTAINER_STATUS_FIELDS, accessToken.reveal());
        if (response == null || response.statusCode() == null) {
            return new StepResult.Retryable("Instagram container status was unavailable");
        }
        String status = response.statusCode().toUpperCase(Locale.ROOT);
        return switch (status) {
            case "IN_PROGRESS" -> new StepResult.Wait(CONTAINER_POLL_INTERVAL, status);
            case "FINISHED" -> StepResult.Done.appendSteps(containerId, status,
                    List.of(nextAfterPolling(context.publication(), action)));
            case "ERROR" -> new StepResult.Fatal("Instagram container processing failed");
            case "EXPIRED" -> expiredContainer(context, creationStep, containerId, action);
            default -> new StepResult.Fatal("Instagram returned an unsupported container status");
        };
    }

    private StepResult expiredContainer(StepContext context, PublicationStep creationStep, String containerId,
            InstagramCarouselStepAction action) {
        boolean resumed = context.step().attempts() > 0 || context.step().waitCount() > 0
                || !clock.instant().isBefore(creationStep.updatedAt().plus(CONTAINER_RESUME_AGE));
        if (!resumed) {
            return new StepResult.Fatal("Instagram container expired before publication could resume");
        }
        return restartExpiredContainer(containerId, action);
    }

    private StepResult restartExpiredContainer(String containerId, InstagramCarouselStepAction action) {
        if (action.cycle() >= MAX_CONTAINER_REBUILDS) {
            return new StepResult.NeedsAttention("Instagram containers expired repeatedly; review and retry the publication");
        }
        return StepResult.Done.appendSteps(containerId, "EXPIRED",
                List.of(action(Kind.CHECK_QUOTA, action.cycle() + 1)));
    }

    private String nextAfterPolling(Publication publication, InstagramCarouselStepAction action) {
        return switch (action.kind()) {
            case POLL_SINGLE -> action(Kind.PUBLISH_SINGLE, action.cycle());
            case POLL_CAROUSEL -> action(Kind.PUBLISH_CAROUSEL, action.cycle());
            case POLL_CHILD -> action.slidePosition() + 1 < slides(publication).size()
                    ? action(Kind.CREATE_CHILD, action.cycle(), action.slidePosition() + 1)
                    : action(Kind.CREATE_CAROUSEL, action.cycle());
            default -> throw new IllegalStateException("Unsupported Instagram container polling action");
        };
    }

    private StepResult publish(StepContext context, InstagramCarouselStepAction action, String igUserId,
            Secret accessToken) {
        Publication publication = context.publication();
        Kind containerKind = action.kind() == Kind.PUBLISH_SINGLE ? Kind.CREATE_SINGLE : Kind.CREATE_CAROUSEL;
        String containerId = completedRef(context, action(containerKind, action.cycle()));
        if (containerId == null) {
            return new StepResult.Fatal("An Instagram publish container reference is missing");
        }

        RecentMediaResponse recent = graphApi.recentMedia(
                config.apiVersion(), igUserId, RECENT_MEDIA_FIELDS, RECENT_MEDIA_LIMIT, accessToken.reveal());
        if (recent == null || recent.data() == null) {
            return new StepResult.NeedsAttention("Instagram could not confirm whether this publication already exists");
        }
        String caption = publication.items().getFirst().text();
        Instant publishAttemptAt = readyAt(context, action);
        Instant earliest = publishAttemptAt.minus(RECENT_MEDIA_LOOKBACK);
        Instant latest = publishAttemptAt.plus(RECENT_MEDIA_LOOKAHEAD);
        for (RecentMedia media : recent.data()) {
            if (media == null || !Objects.equals(caption, media.caption())) {
                continue;
            }
            Instant timestamp = parseTimestamp(media.timestamp());
            if (timestamp == null) {
                return new StepResult.NeedsAttention(
                        "Instagram returned a matching caption without a verifiable timestamp; review before retrying");
            }
            if (!timestamp.isBefore(earliest) && !timestamp.isAfter(latest)) {
                if (media.id() == null || media.id().isBlank()) {
                    return new StepResult.NeedsAttention(
                            "Instagram returned a matching post without an ID; review before retrying");
                }
                return published(media.id(), action.cycle());
            }
        }
        if (recent.data().size() >= RECENT_MEDIA_LIMIT) {
            return new StepResult.NeedsAttention(
                    "Instagram returned a full recent-media page; review the account before retrying");
        }

        MediaContainerResponse response = graphApi.publishMedia(
                config.apiVersion(), igUserId, containerId, accessToken.reveal());
        if (response == null || response.id() == null || response.id().isBlank()) {
            return new StepResult.NeedsAttention(
                    "Instagram may have published the media without returning its ID; review before retrying");
        }
        return published(response.id(), action.cycle());
    }

    private StepResult permalink(Publication publication, Secret accessToken) {
        String mediaId = publication.externalId();
        if (mediaId == null || mediaId.isBlank()) {
            return new StepResult.NeedsAttention("Instagram published media ID is missing; review the account");
        }
        MediaDetailsResponse response = graphApi.mediaDetails(
                config.apiVersion(), mediaId, PERMALINK_FIELDS, accessToken.reveal());
        if (response == null || response.permalink() == null || response.permalink().isBlank()) {
            return new StepResult.Retryable("Instagram has not returned the publication permalink yet");
        }
        return StepResult.Done.published(mediaId, "PUBLISHED", mediaId, response.permalink());
    }

    private StepResult created(MediaContainerResponse response, String pollAction) {
        if (response == null || response.id() == null || response.id().isBlank()) {
            return new StepResult.Fatal("Instagram did not return a media container ID");
        }
        return StepResult.Done.appendSteps(response.id(), "CREATED", List.of(pollAction));
    }

    private StepResult published(String mediaId, int cycle) {
        return new StepResult.Done(mediaId, "PUBLISHED", mediaId, null,
                List.of(action(Kind.PERMALINK, cycle)));
    }

    private String publicImageUrl(UUID assetId, UUID publicationId) {
        if (variants.prepareInstagramJpeg(assetId).isEmpty()) {
            throw new DomainException("Instagram image asset could not be prepared");
        }
        return publicMediaLinks.issue(assetId, publicationId, MEDIA_URL_TTL,
                MediaVariantService.INSTAGRAM_JPEG_VARIANT).url().toString();
    }

    private List<PublicationItemMedia> slides(Publication publication) {
        if (publication.items().size() != 1) {
            return List.of();
        }
        return publication.items().getFirst().media().stream()
                .filter(media -> media.role() == MediaRole.PRIMARY)
                .sorted(Comparator.comparingInt(PublicationItemMedia::position))
                .toList();
    }

    private String completedRef(StepContext context, String expectedAction) {
        PublicationStep step = completedStep(context, expectedAction);
        return step == null ? null : step.externalRef();
    }

    private PublicationStep completedStep(StepContext context, String expectedAction) {
        return context.steps().stream()
                .filter(step -> step.action().equals(expectedAction))
                .filter(step -> step.status() == PublicationStepStatus.DONE)
                .findFirst()
                .orElse(null);
    }

    private Instant readyAt(StepContext context, InstagramCarouselStepAction action) {
        Kind pollKind = action.kind() == Kind.PUBLISH_SINGLE ? Kind.POLL_SINGLE : Kind.POLL_CAROUSEL;
        return context.steps().stream()
                .filter(step -> step.action().equals(action(pollKind, action.cycle())))
                .filter(step -> step.status() == PublicationStepStatus.DONE)
                .map(PublicationStep::updatedAt)
                .findFirst()
                .orElse(context.publication().updatedAt());
    }

    private static Instant parseTimestamp(String timestamp) {
        if (timestamp == null || timestamp.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(timestamp);
        } catch (DateTimeParseException ignored) {
            String normalized = timestamp.replaceFirst("([+-]\\d{2})(\\d{2})$", "$1:$2");
            try {
                return OffsetDateTime.parse(normalized).toInstant();
            } catch (DateTimeParseException invalid) {
                return null;
            }
        }
    }

    private static String action(Kind kind, int cycle) {
        return InstagramCarouselStepAction.of(kind, cycle).value();
    }

    private static String action(Kind kind, int cycle, int slidePosition) {
        return InstagramCarouselStepAction.of(kind, cycle, slidePosition).value();
    }
}
