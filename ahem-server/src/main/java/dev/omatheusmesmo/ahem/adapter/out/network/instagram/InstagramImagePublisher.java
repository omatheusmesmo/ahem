package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.ContainerStatusResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaContainerResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramImageStepAction.Kind;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import dev.omatheusmesmo.ahem.application.network.instagram.InstagramNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;

/**
 * Publishes one image with a caption: one container without a {@code media_type}, then one
 * {@code media_publish} call.
 */
@ApplicationScoped
@Priority(0)
public class InstagramImagePublisher implements PublisherPort {

    private static final String CONTAINER_STATUS_FIELDS = "status_code,status";
    private static final int MAX_NETWORK_TEXT = 500;
    private static final String AI_LABEL_TASK_KIND = "INSTAGRAM_AI_LABEL";
    private static final String AI_LABEL_FALLBACK_STATE = "AI_LABEL_UNSUPPORTED";
    private static final int MAX_CONTAINER_REBUILDS = 2;
    private static final Duration CONTAINER_POLL_INTERVAL = Duration.ofSeconds(5);
    private static final Duration CONTAINER_MAX_PROCESSING_TIME = Duration.ofMinutes(5);
    private static final Duration CONTAINER_RESUME_AGE = Duration.ofHours(23);

    private final InstagramGraphApiResponseHandler errors;
    private final InstagramNetworkConfig config;
    private final InstagramPublishingGate gate;
    private final InstagramFeedPublishing feed;
    private final Clock clock;

    InstagramImagePublisher(
            InstagramGraphApiResponseHandler errors,
            InstagramNetworkConfig config,
            InstagramPublishingGate gate,
            InstagramFeedPublishing feed,
            Clock clock) {
        this.errors = errors;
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
        return Set.of(PublicationFormat.INSTAGRAM_IMAGE);
    }

    @Override
    public List<String> plan(Publication publication) {
        return List.of(action(Kind.CHECK_QUOTA, 0));
    }

    @Override
    public StepResult execute(StepContext context) {
        Optional<InstagramImageStepAction> parsed = InstagramImageStepAction.parse(context.step().action());
        if (parsed.isEmpty()) {
            return new StepResult.Fatal("Unknown Instagram image step");
        }
        Publication publication = context.publication();
        if (publication.network() != Network.INSTAGRAM || publication.format() != PublicationFormat.INSTAGRAM_IMAGE) {
            return new StepResult.Fatal("Instagram image publisher received an incompatible publication");
        }
        return gate.withAccount(publication, "Instagram public media configuration is invalid",
                (igUserId, access) -> executeAction(context, parsed.get(), igUserId, access));
    }

    private StepResult executeAction(StepContext context, InstagramImageStepAction action, String igUserId,
            InstagramAccess access) {
        return switch (action.kind()) {
            case CHECK_QUOTA -> checkQuota(context.publication(), action, igUserId, access);
            case CREATE_IMAGE -> createImage(context.publication(), action, igUserId, access);
            case POLL_IMAGE -> pollContainer(context, action, access);
            case PUBLISH_IMAGE -> publish(context, action, igUserId, access);
            case PERMALINK -> permalink(context, action, access);
        };
    }

    private StepResult checkQuota(Publication publication, InstagramImageStepAction action, String igUserId,
            InstagramAccess access) {
        if (image(publication).isEmpty()) {
            return new StepResult.Fatal("An Instagram image post must contain exactly one image; "
                    + "attach one PNG or JPEG image");
        }
        return gate.quotaRefusal(igUserId, access).orElseGet(() -> StepResult.Done.appendSteps(null,
                "QUOTA_AVAILABLE", List.of(action(Kind.CREATE_IMAGE, action.cycle()))));
    }

    private StepResult createImage(Publication publication, InstagramImageStepAction action, String igUserId,
            InstagramAccess access) {
        String imageUrl = feed.publicImageUrl(publication.ownerId(), image(publication).orElseThrow().mediaAssetId(),
                publication.id());
        String caption = publication.items().getFirst().text();
        String altText = publication.items().getFirst().altText();
        String pollAction = action(Kind.POLL_IMAGE, action.cycle());
        Boolean aiGenerated = publication.aiGenerated() ? Boolean.TRUE : null;
        try {
            return created(createContainer(igUserId, imageUrl, caption, altText, aiGenerated, access),
                    pollAction, "CREATED");
        } catch (WebApplicationException failure) {
            InstagramGraphApiResponseHandler.Failure apiFailure = errors.inspect(failure);
            if (aiGenerated == null || !apiFailure.rejectedParameter("is_ai_generated")) {
                return refusal(apiFailure);
            }
            try {
                return created(createContainer(igUserId, imageUrl, caption, altText, null, access),
                        pollAction, AI_LABEL_FALLBACK_STATE);
            } catch (WebApplicationException fallbackFailure) {
                return refusal(errors.inspect(fallbackFailure));
            }
        }
    }

    private StepResult refusal(InstagramGraphApiResponseHandler.Failure failure) {
        StepResult result = errors.toStepResult(failure);
        if (result instanceof StepResult.Fatal fatal) {
            String explanation = failure.userMessage() == null || failure.userMessage().isBlank()
                    || failure.userMessage().equals(failure.errorMessage())
                            ? ""
                            : " " + LogText.truncate(failure.userMessage(), MAX_NETWORK_TEXT);
            return new StepResult.Fatal("Instagram refused the image post: " + fatal.reason() + "." + explanation
                    + " Check the image, caption and alt text, then create a new publication");
        }
        if (result instanceof StepResult.NeedsAttention attention && !failure.isTokenError()) {
            return new StepResult.NeedsAttention(attention.reason()
                    + ". Grant instagram_business_content_publish (instagram_content_publish with Unified Login)"
                    + " to the app and reconnect the account");
        }
        return result;
    }

    private MediaContainerResponse createContainer(String igUserId, String imageUrl, String caption, String altText,
            Boolean aiGenerated, InstagramAccess access) {
        return access.api().createImagePost(config.apiVersion(), igUserId, imageUrl, caption, altText, aiGenerated,
                access.token());
    }

    private StepResult created(MediaContainerResponse response, String pollAction, String state) {
        if (response == null || response.id() == null || response.id().isBlank()) {
            return new StepResult.Fatal("Instagram did not return a media container ID; retry the publication");
        }
        return StepResult.Done.appendSteps(response.id(), state, List.of(pollAction));
    }

    private StepResult pollContainer(StepContext context, InstagramImageStepAction action, InstagramAccess access) {
        PublicationStep creationStep = completedStep(context, action(Kind.CREATE_IMAGE, action.cycle()));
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
            case "IN_PROGRESS" -> clock.instant().isBefore(creationStep.updatedAt().plus(CONTAINER_MAX_PROCESSING_TIME))
                    ? new StepResult.Wait(CONTAINER_POLL_INTERVAL, status)
                    : new StepResult.NeedsAttention(
                            "Instagram was still processing the image after five minutes; retry the publication");
            case "FINISHED" -> StepResult.Done.appendSteps(containerId, status,
                    List.of(action(Kind.PUBLISH_IMAGE, action.cycle())));
            case "ERROR" -> InstagramFailedContainer.failure(containerFailure(response.status()), response.status());
            case "EXPIRED" -> expiredContainer(context, creationStep, action);
            case "PUBLISHED" -> new StepResult.NeedsAttention(
                    "Instagram reports this image as already published; check the account before retrying");
            default -> new StepResult.Fatal("Instagram returned an unsupported container status");
        };
    }

    private StepResult expiredContainer(StepContext context, PublicationStep creationStep,
            InstagramImageStepAction action) {
        boolean resumed = context.step().attempts() > 0 || context.step().waitCount() > 0
                || !clock.instant().isBefore(creationStep.updatedAt().plus(CONTAINER_RESUME_AGE));
        if (!resumed) {
            return new StepResult.Fatal("Instagram container expired before publication could resume");
        }
        if (action.cycle() >= MAX_CONTAINER_REBUILDS) {
            return new StepResult.NeedsAttention(
                    "Instagram containers expired repeatedly; review and retry the publication");
        }
        return StepResult.Done.appendSteps(creationStep.externalRef(), "EXPIRED",
                List.of(action(Kind.CHECK_QUOTA, action.cycle() + 1)));
    }

    private StepResult publish(StepContext context, InstagramImageStepAction action, String igUserId,
            InstagramAccess access) {
        PublicationStep creationStep = completedStep(context, action(Kind.CREATE_IMAGE, action.cycle()));
        if (creationStep == null || creationStep.externalRef() == null) {
            return new StepResult.Fatal("An Instagram publish container reference is missing");
        }
        PublicationStep pollStep = completedStep(context, action(Kind.POLL_IMAGE, action.cycle()));
        Instant readyAt = pollStep == null ? context.publication().updatedAt() : pollStep.updatedAt();
        try {
            return feed.publishOnce(igUserId, access, creationStep.externalRef(),
                    context.publication().items().getFirst().text(), readyAt,
                    mediaId -> new StepResult.Done(mediaId, "PUBLISHED", mediaId, null,
                            List.of(action(Kind.PERMALINK, action.cycle()))));
        } catch (WebApplicationException failure) {
            return refusal(errors.inspect(failure));
        }
    }

    private StepResult permalink(StepContext context, InstagramImageStepAction action, InstagramAccess access) {
        StepResult result = feed.permalink(context.publication(), access);
        PublicationStep creationStep = completedStep(context, action(Kind.CREATE_IMAGE, action.cycle()));
        if (result instanceof StepResult.Done done && creationStep != null
                && AI_LABEL_FALLBACK_STATE.equals(creationStep.state())) {
            context.manualTasks().open(context.publication().ownerId(), context.publication().id(), AI_LABEL_TASK_KIND,
                    "Turn on the AI label on this post",
                    "Open this post on Instagram and turn on the AI-generated content label.", done.permalink());
        }
        return result;
    }

    private Optional<PublicationItemMedia> image(Publication publication) {
        if (publication.items().size() != 1) {
            return Optional.empty();
        }
        List<PublicationItemMedia> images = publication.items().getFirst().media().stream()
                .filter(media -> media.role() == MediaRole.PRIMARY)
                .toList();
        return images.size() == 1 ? Optional.of(images.getFirst()) : Optional.empty();
    }

    private PublicationStep completedStep(StepContext context, String expectedAction) {
        return context.steps().stream()
                .filter(step -> step.action().equals(expectedAction))
                .filter(step -> step.status() == PublicationStepStatus.DONE)
                .findFirst()
                .orElse(null);
    }

    private static String containerFailure(String status) {
        String reason = status == null || status.isBlank()
                ? "Instagram gave no reason"
                : LogText.truncate(status, MAX_NETWORK_TEXT);
        return "Instagram could not process the image: " + reason
                + ". Upload a JPEG or PNG between 4:5 and 1.91:1, at least 320 pixels wide and at most 8 MiB, "
                + "then create a new publication";
    }

    private static String action(Kind kind, int cycle) {
        return new InstagramImageStepAction(kind, cycle).value();
    }
}
