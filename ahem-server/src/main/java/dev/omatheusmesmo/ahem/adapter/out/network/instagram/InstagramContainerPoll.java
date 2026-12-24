package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.util.Locale;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.ContainerStatusResponse;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.PublicationStep;

/**
 * The part of polling a container that image and carousel posts share: find the container, leave a failed one
 * alone on a retry, ask Instagram for its status and hand the upper-case status code to the format.
 */
final class InstagramContainerPoll {

    private InstagramContainerPoll() {
    }

    static StepResult poll(PublicationStep pollStep, PublicationStep creationStep, String restartAction,
            Function<String, ContainerStatusResponse> statusOf,
            BiFunction<String, ContainerStatusResponse, StepResult> onStatus) {
        if (creationStep == null || creationStep.externalRef() == null) {
            return new StepResult.Fatal("An Instagram media container reference is missing");
        }
        String containerId = creationStep.externalRef();
        Optional<StepResult> afterFailure = InstagramFailedContainer.onRetry(pollStep, containerId, restartAction);
        if (afterFailure.isPresent()) {
            return afterFailure.get();
        }
        ContainerStatusResponse response = statusOf.apply(containerId);
        if (response == null || response.statusCode() == null) {
            return new StepResult.Retryable("Instagram container status was unavailable");
        }
        return onStatus.apply(response.statusCode().toUpperCase(Locale.ROOT), response);
    }
}
