package dev.omatheusmesmo.ahem.support;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

/**
 * Scriptable {@link PublisherPort} for {@link Network#X} in tests.
 */
@ApplicationScoped
@Priority(1)
public class FakePublisher implements PublisherPort {

    private static final List<String> DEFAULT_PLAN = List.of("upload-media", "create-post", "reply-link");

    private final Map<UUID, Script> scripts = new ConcurrentHashMap<>();
    private final List<RecordedCall> calls = Collections.synchronizedList(new ArrayList<>());

    public void reset() {
        scripts.clear();
        calls.clear();
    }

    public Script scriptFor(UUID publicationId) {
        return scripts.computeIfAbsent(publicationId, ignored -> new Script());
    }

    public List<RecordedCall> callsFor(UUID publicationId) {
        synchronized (calls) {
            return calls.stream().filter(call -> call.publicationId().equals(publicationId)).toList();
        }
    }

    @Override
    public Network network() {
        return Network.X;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.X_THREAD);
    }

    @Override
    public List<String> plan(Publication publication) {
        Script script = scripts.get(publication.id());
        return script != null && script.planActions != null ? script.planActions : DEFAULT_PLAN;
    }

    @Override
    public StepResult execute(StepContext context) {
        UUID publicationId = context.publication().id();
        int position = context.step().position();
        calls.add(new RecordedCall(publicationId, position, context.step().action(), context.step().attempts(),
                context.step().waitCount()));

        Script script = scripts.get(publicationId);
        if (script != null) {
            Function<StepContext, StepResult> handler = script.handlers.get(position);
            if (handler != null) {
                return handler.apply(context);
            }
        }

        boolean isLast = position == context.steps().size() - 1;
        String ref = "ext-" + position;
        if (isLast && context.publication().externalId() == null) {
            return StepResult.Done.published(ref, null, "x-post-" + publicationId,
                    "https://x.test/user/status/" + publicationId);
        }
        return StepResult.Done.of(ref);
    }

    public static final class SimulatedCrashError extends Error {
        public SimulatedCrashError(String message) {
            super(message);
        }
    }

    public record RecordedCall(UUID publicationId, int position, String action, int attempts, int waitCount) {
    }

    public static final class Script {

        private List<String> planActions;
        private final Map<Integer, Function<StepContext, StepResult>> handlers = new ConcurrentHashMap<>();

        public Script withPlan(List<String> actions) {
            this.planActions = List.copyOf(actions);
            return this;
        }

        public Script failStepNTimes(int position, int times, StepResult failure) {
            AtomicInteger remaining = new AtomicInteger(times);
            handlers.put(position, context -> {
                if (remaining.getAndDecrement() > 0) {
                    return failure;
                }
                return defaultDone(context);
            });
            return this;
        }

        public Script failStepOnce(int position, StepResult failure) {
            return failStepNTimes(position, 1, failure);
        }

        public Script failStepAlways(int position, StepResult failure) {
            handlers.put(position, ignored -> failure);
            return this;
        }

        public Script waitStepNTimes(int position, int times, Duration retryAfter) {
            return failStepNTimes(position, times, new StepResult.Wait(retryAfter, "pending-check"));
        }

        public Script crashAtStepOnce(int position) {
            AtomicInteger remaining = new AtomicInteger(1);
            handlers.put(position, context -> {
                if (remaining.getAndDecrement() > 0) {
                    throw new SimulatedCrashError("Simulated process crash at step " + position);
                }
                return defaultDone(context);
            });
            return this;
        }

        public Script appendOnStep(int position, List<String> extraActions) {
            AtomicInteger remaining = new AtomicInteger(1);
            handlers.put(position, context -> {
                if (remaining.getAndDecrement() > 0) {
                    return StepResult.Done.appendSteps("init-" + position, "split", extraActions);
                }
                return defaultDone(context);
            });
            return this;
        }

        public Script intercept(int position, Function<StepContext, StepResult> handler) {
            handlers.put(position, handler);
            return this;
        }

        private static StepResult defaultDone(StepContext context) {
            int pos = context.step().position();
            UUID pubId = context.publication().id();
            boolean isLast = pos == context.steps().size() - 1;
            if (isLast && context.publication().externalId() == null) {
                return StepResult.Done.published("ext-" + pos, null, "x-post-" + pubId,
                        "https://x.test/user/status/" + pubId);
            }
            return StepResult.Done.of("ext-" + pos);
        }
    }
}
