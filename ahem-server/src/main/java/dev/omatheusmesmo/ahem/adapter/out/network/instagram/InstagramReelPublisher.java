package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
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

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.ContainerStatusResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaContainerResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaDetailsResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitEntry;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMedia;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMediaResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramReelStepAction.Kind;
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
public class InstagramReelPublisher implements PublisherPort {

    private static final String QUOTA_FIELDS = "quota_usage,config";
    private static final String CONTAINER_STATUS_FIELDS = "status_code,status";
    private static final String RECENT_MEDIA_FIELDS = "id,caption,timestamp";
    private static final String PERMALINK_FIELDS = "permalink";
    private static final String REEL_MEDIA_TYPE = "REELS";
    private static final String AI_LABEL_TASK_KIND = "INSTAGRAM_AI_LABEL";
    private static final String AI_LABEL_FALLBACK_STATE = "AI_LABEL_UNSUPPORTED";
    private static final int RECENT_MEDIA_LIMIT = 100;
    private static final int MAX_CONTAINER_REBUILDS = 2;
    private static final Duration MEDIA_URL_TTL = Duration.ofHours(25);
    private static final Duration MAX_REEL_POLL_INTERVAL = Duration.ofMinutes(1);
    private static final Duration CONTAINER_MAX_PROCESSING_TIME = Duration.ofMinutes(5);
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

    InstagramReelPublisher(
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
        return Set.of(PublicationFormat.INSTAGRAM_REEL);
    }

    @Override
    public List<String> plan(Publication publication) {
        return List.of(action(Kind.CHECK_QUOTA, 0));
    }

    @Override
    public StepResult execute(StepContext context) {
        Optional<InstagramReelStepAction> parsed = InstagramReelStepAction.parse(context.step().action());
        if (parsed.isEmpty()) {
            return new StepResult.Fatal("Unknown Instagram Reel step");
        }
        Publication publication = context.publication();
        if (publication.network() != Network.INSTAGRAM || publication.format() != PublicationFormat.INSTAGRAM_REEL) {
            return new StepResult.Fatal("Instagram Reel publisher received an incompatible publication");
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
            return new StepResult.NeedsAttention("Instagram Reel configuration is invalid");
        } catch (IllegalStateException missingState) {
            return new StepResult.NeedsAttention("Instagram publishing configuration or media is unavailable");
        } catch (RuntimeException failure) {
            return new StepResult.Retryable("Instagram Graph API request failed");
        }
    }

    private StepResult executeAction(StepContext context, InstagramReelStepAction action, String igUserId,
            Secret accessToken) {
        return switch (action.kind()) {
            case CHECK_QUOTA -> checkQuota(context.publication(), action, igUserId, accessToken);
            case CREATE_REEL -> createReel(context.publication(), action, igUserId, accessToken);
            case POLL_REEL -> pollContainer(context, action, igUserId, accessToken);
            case PUBLISH_REEL -> publish(context, action, igUserId, accessToken);
            case PERMALINK -> permalink(context, action, accessToken);
        };
    }

    private StepResult checkQuota(Publication publication, InstagramReelStepAction action, String igUserId,
            Secret accessToken) {
        if (publication.items().size() != 1 || primaryVideo(publication).isEmpty()) {
            return new StepResult.Fatal("An Instagram Reel must contain one item with one primary video");
        }
        if (config.reelThumbOffsetMs() < 0) {
            return new StepResult.NeedsAttention("Instagram Reel thumb offset cannot be negative");
        }
        if (config.reelPollInterval() == null || config.reelPollInterval().isNegative()
                || config.reelPollInterval().isZero()
                || config.reelPollInterval().compareTo(MAX_REEL_POLL_INTERVAL) > 0) {
            return new StepResult.NeedsAttention(
                    "Instagram Reel poll interval must be greater than zero and at most one minute");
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
        return StepResult.Done.appendSteps(null, "QUOTA_AVAILABLE", List.of(action(Kind.CREATE_REEL, action.cycle())));
    }

    private StepResult createReel(Publication publication, InstagramReelStepAction action, String igUserId,
            Secret accessToken) {
        UUID videoId = primaryVideo(publication).orElseThrow().mediaAssetId();
        String videoUrl = publicMediaLinks.issue(videoId, publication.id(), MEDIA_URL_TTL).url().toString();
        String coverUrl = cover(publication)
                .map(media -> publicCoverUrl(media.mediaAssetId(), publication.id()))
                .orElse(null);
        Long thumbOffset = coverUrl == null ? config.reelThumbOffsetMs() : null;
        String caption = publication.items().getFirst().text();
        String pollAction = action(Kind.POLL_REEL, action.cycle());

        if (!publication.aiGenerated()) {
            return created(createWithoutAiLabel(igUserId, videoUrl, caption, coverUrl, thumbOffset, accessToken),
                    pollAction, "CREATED");
        }
        try {
            MediaContainerResponse response = graphApi.createAiReel(config.apiVersion(), igUserId, REEL_MEDIA_TYPE,
                    videoUrl, caption, config.shareToFeed(), coverUrl, thumbOffset, true, accessToken.reveal());
            return created(response, pollAction, "CREATED");
        } catch (WebApplicationException failure) {
            InstagramGraphApiResponseHandler.Failure apiFailure = errors.inspect(failure);
            if (!apiFailure.rejectedParameter("is_ai_generated")) {
                return errors.toStepResult(apiFailure);
            }
            MediaContainerResponse fallback = createWithoutAiLabel(igUserId, videoUrl, caption, coverUrl, thumbOffset,
                    accessToken);
            return created(fallback, pollAction, AI_LABEL_FALLBACK_STATE);
        }
    }

    private MediaContainerResponse createWithoutAiLabel(String igUserId, String videoUrl, String caption,
            String coverUrl, Long thumbOffset, Secret accessToken) {
        return graphApi.createReel(config.apiVersion(), igUserId, REEL_MEDIA_TYPE, videoUrl, caption,
                config.shareToFeed(), coverUrl, thumbOffset, accessToken.reveal());
    }

    private StepResult pollContainer(StepContext context, InstagramReelStepAction action, String igUserId,
            Secret accessToken) {
        String createAction = action(Kind.CREATE_REEL, action.cycle());
        PublicationStep creationStep = completedStep(context, createAction);
        if (creationStep == null || creationStep.externalRef() == null) {
            return new StepResult.Fatal("An Instagram Reel media container reference is missing");
        }
        Duration pollInterval = config.reelPollInterval();
        Instant firstPollAt = creationStep.updatedAt().plus(pollInterval);
        Instant deadline = creationStep.updatedAt().plus(CONTAINER_MAX_PROCESSING_TIME);
        Instant now = clock.instant();
        if (now.isBefore(firstPollAt)) {
            return new StepResult.Wait(Duration.between(now, firstPollAt));
        }
        if (now.isAfter(deadline)) {
            return new StepResult.NeedsAttention("Instagram Reel processing exceeded the five-minute limit");
        }

        ContainerStatusResponse response = graphApi.containerStatus(
                config.apiVersion(), creationStep.externalRef(), CONTAINER_STATUS_FIELDS, accessToken.reveal());
        if (response == null || response.statusCode() == null) {
            return new StepResult.Retryable("Instagram Reel processing status was unavailable");
        }
        String status = response.statusCode().toUpperCase(Locale.ROOT);
        return switch (status) {
            case "IN_PROGRESS" -> now.isBefore(deadline)
                    ? new StepResult.Wait(Duration.between(now, deadline).compareTo(pollInterval) < 0
                            ? Duration.between(now, deadline)
                            : pollInterval, status)
                    : new StepResult.NeedsAttention("Instagram Reel processing exceeded the five-minute limit");
            case "FINISHED" -> StepResult.Done.appendSteps(creationStep.externalRef(), status,
                    List.of(action(Kind.PUBLISH_REEL, action.cycle())));
            case "PUBLISHED" -> confirmPublished(context, action, igUserId, accessToken);
            case "ERROR" -> new StepResult.Fatal(containerFailure(response.status()));
            case "EXPIRED" -> expiredContainer(context, creationStep, action);
            default -> new StepResult.Fatal("Instagram returned an unsupported Reel container status");
        };
    }

    private StepResult confirmPublished(StepContext context, InstagramReelStepAction action, String igUserId,
            Secret accessToken) {
        RecentMediaResponse recent = graphApi.recentMedia(
                config.apiVersion(), igUserId, RECENT_MEDIA_FIELDS, RECENT_MEDIA_LIMIT, accessToken.reveal());
        if (recent == null || recent.data() == null) {
            return new StepResult.NeedsAttention("Instagram reports the Reel as published but its media could not be verified");
        }
        String caption = context.publication().items().getFirst().text();
        Instant now = clock.instant();
        Instant earliest = now.minus(RECENT_MEDIA_LOOKBACK);
        Instant latest = now.plus(RECENT_MEDIA_LOOKAHEAD);
        for (RecentMedia media : recent.data()) {
            if (media == null || !Objects.equals(caption, media.caption())) {
                continue;
            }
            Instant timestamp = parseTimestamp(media.timestamp());
            if (timestamp == null) {
                return new StepResult.NeedsAttention(
                        "Instagram reports the Reel as published but its media timestamp could not be verified");
            }
            if (!timestamp.isBefore(earliest) && !timestamp.isAfter(latest)) {
                if (media.id() == null || media.id().isBlank()) {
                    return new StepResult.NeedsAttention(
                            "Instagram reports the Reel as published but its media ID is missing");
                }
                return published(media.id(), action.cycle());
            }
        }
        return new StepResult.NeedsAttention(
                "Instagram reports the Reel as published but no matching recent media was found");
    }

    private StepResult expiredContainer(StepContext context, PublicationStep creationStep,
            InstagramReelStepAction action) {
        boolean resumed = context.step().attempts() > 0 || context.step().waitCount() > 0
                || !clock.instant().isBefore(creationStep.updatedAt().plus(CONTAINER_RESUME_AGE));
        if (!resumed) {
            return new StepResult.Fatal("Instagram Reel container expired before publication could resume");
        }
        if (action.cycle() >= MAX_CONTAINER_REBUILDS) {
            return new StepResult.NeedsAttention(
                    "Instagram Reel containers expired repeatedly; review and retry the publication");
        }
        return StepResult.Done.appendSteps(creationStep.externalRef(), "EXPIRED",
                List.of(action(Kind.CHECK_QUOTA, action.cycle() + 1)));
    }

    private StepResult publish(StepContext context, InstagramReelStepAction action, String igUserId,
            Secret accessToken) {
        Publication publication = context.publication();
        String containerId = completedRef(context, action(Kind.CREATE_REEL, action.cycle()));
        if (containerId == null) {
            return new StepResult.Fatal("An Instagram Reel publish container reference is missing");
        }

        RecentMediaResponse recent = graphApi.recentMedia(
                config.apiVersion(), igUserId, RECENT_MEDIA_FIELDS, RECENT_MEDIA_LIMIT, accessToken.reveal());
        if (recent == null || recent.data() == null) {
            return new StepResult.NeedsAttention("Instagram could not confirm whether this Reel already exists");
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
                        "Instagram returned a matching Reel caption without a verifiable timestamp; review before retrying");
            }
            if (!timestamp.isBefore(earliest) && !timestamp.isAfter(latest)) {
                if (media.id() == null || media.id().isBlank()) {
                    return new StepResult.NeedsAttention(
                            "Instagram returned a matching Reel without an ID; review before retrying");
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
                    "Instagram may have published the Reel without returning its ID; review before retrying");
        }
        return published(response.id(), action.cycle());
    }

    private StepResult permalink(StepContext context, InstagramReelStepAction action, Secret accessToken) {
        Publication publication = context.publication();
        String mediaId = publication.externalId();
        if (mediaId == null || mediaId.isBlank()) {
            return new StepResult.NeedsAttention("Instagram published Reel ID is missing; review the account");
        }
        MediaDetailsResponse response = graphApi.mediaDetails(
                config.apiVersion(), mediaId, PERMALINK_FIELDS, accessToken.reveal());
        if (response == null || response.permalink() == null || response.permalink().isBlank()) {
            return new StepResult.Retryable("Instagram has not returned the Reel permalink yet");
        }
        PublicationStep creationStep = completedStep(context, action(Kind.CREATE_REEL, action.cycle()));
        if (creationStep != null && AI_LABEL_FALLBACK_STATE.equals(creationStep.state())) {
            context.manualTasks().open(publication.id(), AI_LABEL_TASK_KIND, "Turn on the AI label on this Reel",
                    "Open this Reel on Instagram and turn on the AI-generated content label.", response.permalink());
        }
        return StepResult.Done.published(mediaId, "PUBLISHED", mediaId, response.permalink());
    }

    private StepResult created(MediaContainerResponse response, String pollAction, String state) {
        if (response == null || response.id() == null || response.id().isBlank()) {
            return new StepResult.Fatal("Instagram did not return a Reel media container ID");
        }
        return StepResult.Done.appendSteps(response.id(), state, List.of(pollAction));
    }

    private StepResult published(String mediaId, int cycle) {
        return new StepResult.Done(mediaId, "PUBLISHED", mediaId, null,
                List.of(action(Kind.PERMALINK, cycle)));
    }

    private String publicCoverUrl(UUID assetId, UUID publicationId) {
        if (variants.prepareInstagramReelCoverJpeg(assetId).isEmpty()) {
            throw new DomainException("Instagram Reel cover asset could not be prepared");
        }
        return publicMediaLinks.issue(assetId, publicationId, MEDIA_URL_TTL,
                MediaVariantService.INSTAGRAM_REEL_COVER_JPEG_VARIANT).url().toString();
    }

    private Optional<PublicationItemMedia> primaryVideo(Publication publication) {
        if (publication.items().size() != 1) {
            return Optional.empty();
        }
        List<PublicationItemMedia> videos = publication.items().getFirst().media().stream()
                .filter(media -> media.role() == MediaRole.PRIMARY)
                .sorted(Comparator.comparingInt(PublicationItemMedia::position))
                .toList();
        return videos.size() == 1 ? Optional.of(videos.getFirst()) : Optional.empty();
    }

    private Optional<PublicationItemMedia> cover(Publication publication) {
        if (publication.items().size() != 1) {
            return Optional.empty();
        }
        return publication.items().getFirst().media().stream()
                .filter(media -> media.role() == MediaRole.THUMBNAIL)
                .findFirst();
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

    private Instant readyAt(StepContext context, InstagramReelStepAction action) {
        return context.steps().stream()
                .filter(step -> step.action().equals(action(Kind.POLL_REEL, action.cycle())))
                .filter(step -> step.status() == PublicationStepStatus.DONE)
                .map(PublicationStep::updatedAt)
                .findFirst()
                .orElse(context.publication().updatedAt());
    }

    private static String containerFailure(String status) {
        return status == null || status.isBlank()
                ? "Instagram Reel container processing failed without a status detail"
                : "Instagram Reel container processing failed: " + InstagramGraphApiResponseHandler.sanitize(status);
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
        return InstagramReelStepAction.of(kind, cycle).value();
    }
}
