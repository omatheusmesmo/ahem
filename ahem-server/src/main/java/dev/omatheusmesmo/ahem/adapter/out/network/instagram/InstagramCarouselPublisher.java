package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselStepAction.Kind;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.ContainerStatusResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaContainerResponse;
import dev.omatheusmesmo.ahem.application.network.instagram.InstagramNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.MediaConstraintPolicy;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;

@ApplicationScoped
@Priority(0)
public class InstagramCarouselPublisher implements PublisherPort {

    private static final String CONTAINER_STATUS_FIELDS = "status_code,status";
    private static final String CAROUSEL_MEDIA_TYPE = "CAROUSEL";
    private static final int MAX_SLIDES = MediaConstraintPolicy
            .forFormat(PublicationFormat.INSTAGRAM_CAROUSEL).maxItems();
    private static final int MAX_CONTAINER_REBUILDS = 2;
    private static final Duration CONTAINER_POLL_INTERVAL = Duration.ofSeconds(2);
    private static final Duration CONTAINER_RESUME_AGE = Duration.ofHours(23);

    private final InstagramNetworkConfig config;
    private final InstagramPublishingGate gate;
    private final InstagramFeedPublishing feed;
    private final Clock clock;

    InstagramCarouselPublisher(
            InstagramNetworkConfig config,
            InstagramPublishingGate gate,
            InstagramFeedPublishing feed,
            Clock clock) {
        this.config = config;
        this.gate = gate;
        this.feed = feed;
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

        return gate.withAccount(publication, "Instagram public media configuration is invalid",
                (igUserId, access) -> executeAction(context, parsed.get(), igUserId, access));
    }

    private StepResult executeAction(StepContext context, InstagramCarouselStepAction action, String igUserId,
            InstagramAccess access) {
        return switch (action.kind()) {
            case CHECK_QUOTA -> checkQuota(context.publication(), action, igUserId, access);
            case CREATE_CHILD -> createChild(context.publication(), action, igUserId, access);
            case POLL_CHILD, POLL_SINGLE, POLL_CAROUSEL -> pollContainer(context, action, igUserId, access);
            case CREATE_SINGLE -> createSingle(context.publication(), action, igUserId, access);
            case CREATE_CAROUSEL -> createCarousel(context, action, igUserId, access);
            case PUBLISH_SINGLE, PUBLISH_CAROUSEL -> publish(context, action, igUserId, access);
            case PERMALINK -> feed.permalink(context.publication(), access);
        };
    }

    private StepResult checkQuota(Publication publication, InstagramCarouselStepAction action, String igUserId,
            InstagramAccess access) {
        if (publication.items().size() != 1) {
            return new StepResult.Fatal("An Instagram image publication must contain one content item");
        }
        List<PublicationItemMedia> slides = slides(publication);
        if (slides.isEmpty() || slides.size() > MAX_SLIDES) {
            return new StepResult.Fatal("An Instagram image publication must contain one to ten images");
        }

        Optional<StepResult> refusal = gate.quotaRefusal(igUserId, access);
        if (refusal.isPresent()) {
            return refusal.get();
        }

        Kind next = slides.size() == 1 ? Kind.CREATE_SINGLE : Kind.CREATE_CHILD;
        String nextAction = next == Kind.CREATE_SINGLE
                ? action(next, action.cycle())
                : action(next, action.cycle(), 0);
        return StepResult.Done.appendSteps(null, "QUOTA_AVAILABLE", List.of(nextAction));
    }

    private StepResult createChild(Publication publication, InstagramCarouselStepAction action, String igUserId,
            InstagramAccess access) {
        List<PublicationItemMedia> slides = slides(publication);
        if (action.slidePosition() >= slides.size()) {
            return new StepResult.Fatal("Instagram carousel slide position is invalid");
        }
        UUID assetId = slides.get(action.slidePosition()).mediaAssetId();
        String imageUrl = feed.publicImageUrl(publication.ownerId(), assetId, publication.id());
        MediaContainerResponse response = publication.aiGenerated()
                ? access.api().createAiCarouselChild(config.apiVersion(), igUserId, imageUrl, true, true,
                        access.token())
                : access.api().createCarouselChild(config.apiVersion(), igUserId, imageUrl, true, access.token());
        return created(response, action(Kind.POLL_CHILD, action.cycle(), action.slidePosition()));
    }

    private StepResult createSingle(Publication publication, InstagramCarouselStepAction action, String igUserId,
            InstagramAccess access) {
        List<PublicationItemMedia> slides = slides(publication);
        if (slides.size() != 1) {
            return new StepResult.Fatal("An Instagram single-image post must contain exactly one image");
        }
        String imageUrl = feed.publicImageUrl(publication.ownerId(), slides.getFirst().mediaAssetId(), publication.id());
        String caption = publication.items().getFirst().text();
        MediaContainerResponse response = publication.aiGenerated()
                ? access.api().createAiSingleImage(config.apiVersion(), igUserId, imageUrl, caption, true,
                        access.token())
                : access.api().createSingleImage(config.apiVersion(), igUserId, imageUrl, caption, access.token());
        return created(response, action(Kind.POLL_SINGLE, action.cycle()));
    }

    private StepResult createCarousel(StepContext context, InstagramCarouselStepAction action, String igUserId,
            InstagramAccess access) {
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
                ? access.api().createAiCarousel(config.apiVersion(), igUserId, CAROUSEL_MEDIA_TYPE, joinedChildren,
                        caption, true, access.token())
                : access.api().createCarousel(config.apiVersion(), igUserId, CAROUSEL_MEDIA_TYPE, joinedChildren,
                        caption, access.token());
        return created(response, action(Kind.POLL_CAROUSEL, action.cycle()));
    }

    private StepResult pollContainer(StepContext context, InstagramCarouselStepAction action, String igUserId,
            InstagramAccess access) {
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
        Optional<StepResult> afterFailure = InstagramFailedContainer.onRetry(context.step(), containerId,
                action(Kind.CHECK_QUOTA, action.cycle() + 1));
        if (afterFailure.isPresent()) {
            return afterFailure.get();
        }
        ContainerStatusResponse response = access.api().containerStatus(
                config.apiVersion(), containerId, CONTAINER_STATUS_FIELDS, access.token());
        if (response == null || response.statusCode() == null) {
            return new StepResult.Retryable("Instagram container status was unavailable");
        }
        String status = response.statusCode().toUpperCase(Locale.ROOT);
        return switch (status) {
            case "IN_PROGRESS" -> new StepResult.Wait(CONTAINER_POLL_INTERVAL, status);
            case "FINISHED" -> StepResult.Done.appendSteps(containerId, status,
                    List.of(nextAfterPolling(context.publication(), action)));
            case "ERROR" -> InstagramFailedContainer.failure("Instagram container processing failed",
                    response.status());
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
            InstagramAccess access) {
        Publication publication = context.publication();
        Kind containerKind = action.kind() == Kind.PUBLISH_SINGLE ? Kind.CREATE_SINGLE : Kind.CREATE_CAROUSEL;
        String containerId = completedRef(context, action(containerKind, action.cycle()));
        if (containerId == null) {
            return new StepResult.Fatal("An Instagram publish container reference is missing");
        }

        return feed.publishOnce(igUserId, access, containerId, publication.items().getFirst().text(),
                readyAt(context, action), mediaId -> published(mediaId, action.cycle()));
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

    private static String action(Kind kind, int cycle) {
        return InstagramCarouselStepAction.of(kind, cycle).value();
    }

    private static String action(Kind kind, int cycle, int slidePosition) {
        return InstagramCarouselStepAction.of(kind, cycle, slidePosition).value();
    }
}
