package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.util.List;
import java.util.Optional;

import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.PublicationStep;

/**
 * What happens to a container that Instagram answered with {@code ERROR}. The publication fails and the poll
 * step remembers why. A retry by a person then starts a new cycle of containers, because Instagram never
 * finishes a failed one. A container refused as spam (subcode {@code 2207051}) is not sent again (ADR 0002).
 */
final class InstagramFailedContainer {

    private static final String FAILED_STATE = "CONTAINER_ERROR";
    private static final String REFUSED_STATE = "CONTAINER_REFUSED";
    private static final String SPAM_SUBCODE = "2207051";

    private InstagramFailedContainer() {
    }

    static StepResult.Fatal failure(String reason, String networkStatus) {
        boolean refused = networkStatus != null && networkStatus.contains(SPAM_SUBCODE);
        return new StepResult.Fatal(reason, refused ? REFUSED_STATE : FAILED_STATE);
    }

    /**
     * The answer for a poll step that runs again after its container failed, without asking Instagram about
     * that container. Empty for a poll step whose container has not failed.
     */
    static Optional<StepResult> onRetry(PublicationStep pollStep, String containerId, String restartAction) {
        if (REFUSED_STATE.equals(pollStep.state())) {
            return Optional.of(new StepResult.Fatal(
                    "Instagram refused this content as suspected spam (2207051), so it is not sent again",
                    REFUSED_STATE));
        }
        if (FAILED_STATE.equals(pollStep.state())) {
            return Optional.of(StepResult.Done.appendSteps(containerId, FAILED_STATE, List.of(restartAction)));
        }
        return Optional.empty();
    }
}
