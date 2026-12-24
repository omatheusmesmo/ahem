package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import dev.omatheusmesmo.ahem.application.logging.LogText;

/**
 * Outcome returned by {@link dev.omatheusmesmo.ahem.application.port.PublisherPort#execute(StepContext)}.
 */
public sealed interface StepResult {

    /**
     * The step succeeded. Adapters may attach an external reference id, intermediate step state, the
     * publication's external id/permalink when established, or extra actions to append to the plan.
     */
    record Done(
            String externalRef,
            String state,
            String publicationExternalId,
            String permalink,
            List<String> appendedActions) implements StepResult {

        public Done {
            appendedActions = appendedActions == null ? List.of() : List.copyOf(appendedActions);
        }

        public static Done of(String externalRef) {
            return new Done(externalRef, null, null, null, List.of());
        }

        public static Done of(String externalRef, String state) {
            return new Done(externalRef, state, null, null, List.of());
        }

        public static Done published(String externalRef, String state, String publicationExternalId,
                String permalink) {
            return new Done(externalRef, state, publicationExternalId, permalink, List.of());
        }

        public static Done appendSteps(String externalRef, String state, List<String> appendedActions) {
            return new Done(externalRef, state, null, null, appendedActions);
        }
    }

    /**
     * Remote processing is still running. Re-polls after {@code retryAfter} without consuming
     * retry attempts.
     */
    record Wait(Duration retryAfter, String state) implements StepResult {

        public Wait {
            Objects.requireNonNull(retryAfter, "retryAfter");
            if (retryAfter.isNegative()) {
                retryAfter = Duration.ZERO;
            }
        }

        public Wait(Duration retryAfter) {
            this(retryAfter, null);
        }
    }

    /**
     * Transient failure (network error, 5xx or rate limit). Uses exponential backoff or
     * {@code retryAfter} when larger, up to {@code ahem.scheduler.max-attempts}.
     */
    record Retryable(String reason, Duration retryAfter) implements StepResult {

        public Retryable {
            reason = LogText.storedReason(Objects.requireNonNull(reason, "reason"));
            if (retryAfter != null && retryAfter.isNegative()) {
                retryAfter = Duration.ZERO;
            }
        }

        public Retryable(String reason) {
            this(reason, null);
        }
    }

    /**
     * Non-retryable failure such as policy rejection, duplicate content or invalid input. Moves the
     * publication to {@code FAILED} immediately. An optional {@code state} is kept on the failed step, so
     * that the adapter can read it if a person retries the publication.
     */
    record Fatal(String reason, String state) implements StepResult {

        public Fatal {
            reason = LogText.storedReason(Objects.requireNonNull(reason, "reason"));
        }

        public Fatal(String reason) {
            this(reason, null);
        }
    }

    /**
     * Operator action required (missing credits, revoked account or cap exceeded). Moves the
     * publication to {@code NEEDS_ATTENTION} immediately.
     */
    record NeedsAttention(String reason) implements StepResult {

        public NeedsAttention {
            reason = LogText.storedReason(Objects.requireNonNull(reason, "reason"));
        }
    }
}
