package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.ContainerStatusResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaContainerResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaDetailsResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMedia;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMediaResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramReelStepAction.Kind;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import dev.omatheusmesmo.ahem.application.media.MediaVariantService;
import dev.omatheusmesmo.ahem.application.network.instagram.InstagramNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;

@ApplicationScoped
@Priority(0)
public class InstagramReelPublisher implements PublisherPort {

    private static final String CONTAINER_STATUS_FIELDS = "status_code,status";
    private static final int MAX_NETWORK_TEXT = 500;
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

    private final InstagramGraphApiResponseHandler errors;
    private final InstagramNetworkConfig config;
    private final InstagramPublishingGate gate;
    private final MediaVariantService variants;
    private final PublicMediaLinks publicMediaLinks;
    private final Clock clock;
    private final InstagramFetchHint fetchHint;

    InstagramReelPublisher(
            InstagramGraphApiResponseHandler errors,
            InstagramNetworkConfig config,
            InstagramPublishingGate gate,
            MediaVariantService variants,
            PublicMediaLinks publicMediaLinks,
            Clock clock,
            InstagramFetchHint fetchHint) {
        this.errors = errors;
        this.config = config;
        this.gate = gate;
        this.variants = variants;
        this.publicMediaLinks = publicMediaLinks;
        this.clock = clock;
        this.fetchHint = fetchHint;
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

        return gate.withAccount(publication, "Instagram Reel configuration is invalid",
                (igUserId, access) -> executeAction(context, parsed.get(), igUserId, access));
    }

    private StepResult executeAction(StepContext context, InstagramReelStepAction action, String igUserId,
            InstagramAccess access) {
        return switch (action.kind()) {
            case CHECK_QUOTA -> checkQuota(context.publication(), action, igUserId, access);
            case CREATE_REEL -> createReel(context.publication(), action, igUserId, access);
            case POLL_REEL -> pollContainer(context, action, igUserId, access);
            case PUBLISH_REEL -> publish(context, action, igUserId, access);
            case PERMALINK -> permalink(context, action, access);
        };
    }

    private StepResult checkQuota(Publication publication, InstagramReelStepAction action, String igUserId,
            InstagramAccess access) {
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

        return gate.quotaRefusal(igUserId, access).orElseGet(() -> StepResult.Done.appendSteps(null,
                "QUOTA_AVAILABLE", List.of(action(Kind.CREATE_REEL, action.cycle()))));
    }

    private StepResult createReel(Publication publication, InstagramReelStepAction action, String igUserId,
            InstagramAccess access) {
        UUID videoId = primaryVideo(publication).orElseThrow().mediaAssetId();
        String videoUrl = publicMediaLinks.issue(publication.ownerId(), videoId, publication.id(), MEDIA_URL_TTL).url()
                .toString();
        String coverUrl = cover(publication)
                .map(media -> publicCoverUrl(publication.ownerId(), media.mediaAssetId(), publication.id()))
                .orElse(null);
        Long thumbOffset = coverUrl == null ? config.reelThumbOffsetMs() : null;
        String caption = publication.items().getFirst().text();
        String pollAction = action(Kind.POLL_REEL, action.cycle());

        if (!publication.aiGenerated()) {
            return created(createWithoutAiLabel(igUserId, videoUrl, caption, coverUrl, thumbOffset, access),
                    pollAction, "CREATED");
        }
        try {
            MediaContainerResponse response = access.api().createAiReel(config.apiVersion(), igUserId, REEL_MEDIA_TYPE,
                    videoUrl, caption, config.shareToFeed(), coverUrl, thumbOffset, true, access.token());
            return created(response, pollAction, "CREATED");
        } catch (WebApplicationException failure) {
            InstagramGraphApiResponseHandler.Failure apiFailure = errors.inspect(failure);
            if (!apiFailure.rejectedParameter("is_ai_generated")) {
                return errors.toStepResult(apiFailure);
            }
            MediaContainerResponse fallback = createWithoutAiLabel(igUserId, videoUrl, caption, coverUrl, thumbOffset,
                    access);
            return created(fallback, pollAction, AI_LABEL_FALLBACK_STATE);
        }
    }

    private MediaContainerResponse createWithoutAiLabel(String igUserId, String videoUrl, String caption,
            String coverUrl, Long thumbOffset, InstagramAccess access) {
        return access.api().createReel(config.apiVersion(), igUserId, REEL_MEDIA_TYPE, videoUrl, caption,
                config.shareToFeed(), coverUrl, thumbOffset, access.token());
    }

    private StepResult pollContainer(StepContext context, InstagramReelStepAction action, String igUserId,
            InstagramAccess access) {
        String createAction = action(Kind.CREATE_REEL, action.cycle());
        PublicationStep creationStep = completedStep(context, createAction);
        if (creationStep == null || creationStep.externalRef() == null) {
            return new StepResult.Fatal("An Instagram Reel media container reference is missing");
        }
        Optional<StepResult> afterFailure = InstagramFailedContainer.onRetry(context.step(),
                creationStep.externalRef(), action(Kind.CHECK_QUOTA, action.cycle() + 1));
        if (afterFailure.isPresent()) {
            return afterFailure.get();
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

        ContainerStatusResponse response = access.api().containerStatus(
                config.apiVersion(), creationStep.externalRef(), CONTAINER_STATUS_FIELDS, access.token());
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
            case "PUBLISHED" -> confirmPublished(context, action, igUserId, access);
            case "ERROR" -> fetchHint.failure(containerFailure(response.status()), response.status(),
                    context.publication().id(), creationStep.updatedAt());
            case "EXPIRED" -> expiredContainer(context, creationStep, action);
            default -> new StepResult.Fatal("Instagram returned an unsupported Reel container status");
        };
    }

    private StepResult confirmPublished(StepContext context, InstagramReelStepAction action, String igUserId,
            InstagramAccess access) {
        RecentMediaResponse recent = access.api().recentMedia(
                config.apiVersion(), igUserId, RECENT_MEDIA_FIELDS, RECENT_MEDIA_LIMIT, access.token());
        if (recent == null || recent.data() == null) {
            return new StepResult.NeedsAttention("Instagram reports the Reel as published but its media could not be verified");
        }
        String caption = context.publication().items().getFirst().text();
        Instant now = clock.instant();
        Instant earliest = now.minus(RECENT_MEDIA_LOOKBACK);
        Instant latest = now.plus(RECENT_MEDIA_LOOKAHEAD);
        for (RecentMedia media : recent.data()) {
            if (media == null || !caption.equals(Objects.requireNonNullElse(media.caption(), ""))) {
                continue;
            }
            Instant timestamp = InstagramFeedPublishing.parseTimestamp(media.timestamp());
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
            InstagramAccess access) {
        Publication publication = context.publication();
        String containerId = completedRef(context, action(Kind.CREATE_REEL, action.cycle()));
        if (containerId == null) {
            return new StepResult.Fatal("An Instagram Reel publish container reference is missing");
        }

        RecentMediaResponse recent = access.api().recentMedia(
                config.apiVersion(), igUserId, RECENT_MEDIA_FIELDS, RECENT_MEDIA_LIMIT, access.token());
        if (recent == null || recent.data() == null) {
            return new StepResult.NeedsAttention("Instagram could not confirm whether this Reel already exists");
        }
        String caption = publication.items().getFirst().text();
        Instant publishAttemptAt = readyAt(context, action);
        Instant earliest = publishAttemptAt.minus(RECENT_MEDIA_LOOKBACK);
        Instant latest = publishAttemptAt.plus(RECENT_MEDIA_LOOKAHEAD);
        for (RecentMedia media : recent.data()) {
            if (media == null || !caption.equals(Objects.requireNonNullElse(media.caption(), ""))) {
                continue;
            }
            Instant timestamp = InstagramFeedPublishing.parseTimestamp(media.timestamp());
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
        if (InstagramFeedPublishing.matchMayBeBeyondPage(recent.data(), earliest, RECENT_MEDIA_LIMIT)) {
            return new StepResult.NeedsAttention(
                    "Instagram returned a full recent-media page; review the account before retrying");
        }

        MediaContainerResponse response = access.api().publishMedia(
                config.apiVersion(), igUserId, containerId, access.token());
        if (response == null || response.id() == null || response.id().isBlank()) {
            return new StepResult.NeedsAttention(
                    "Instagram may have published the Reel without returning its ID; review before retrying");
        }
        return published(response.id(), action.cycle());
    }

    private StepResult permalink(StepContext context, InstagramReelStepAction action, InstagramAccess access) {
        Publication publication = context.publication();
        String mediaId = publication.externalId();
        if (mediaId == null || mediaId.isBlank()) {
            return new StepResult.NeedsAttention("Instagram published Reel ID is missing; review the account");
        }
        MediaDetailsResponse response = access.api().mediaDetails(
                config.apiVersion(), mediaId, PERMALINK_FIELDS, access.token());
        if (response == null || response.permalink() == null || response.permalink().isBlank()) {
            return new StepResult.Retryable("Instagram has not returned the Reel permalink yet");
        }
        PublicationStep creationStep = completedStep(context, action(Kind.CREATE_REEL, action.cycle()));
        if (creationStep != null && AI_LABEL_FALLBACK_STATE.equals(creationStep.state())) {
            context.manualTasks().open(publication.ownerId(), publication.id(), AI_LABEL_TASK_KIND,
                    "Turn on the AI label on this Reel",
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

    private String publicCoverUrl(UUID ownerId, UUID assetId, UUID publicationId) {
        if (variants.prepareInstagramReelCoverJpegForPublishing(ownerId, assetId).isEmpty()) {
            throw new DomainException("Instagram Reel cover asset could not be prepared");
        }
        return publicMediaLinks.issue(ownerId, assetId, publicationId, MEDIA_URL_TTL,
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
                : "Instagram Reel container processing failed: " + LogText.truncate(status, MAX_NETWORK_TEXT);
    }

    private static String action(Kind kind, int cycle) {
        return InstagramReelStepAction.of(kind, cycle).value();
    }
}
