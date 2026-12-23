package dev.omatheusmesmo.ahem.application.publishing;

import java.util.List;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

/**
 * Deterministic three-step publisher used only when explicitly enabled for packaged integration
 * tests ({@code ahem.scheduler.loopback-publisher-enabled=true}).
 */
@ApplicationScoped
class LoopbackPublisher implements PublisherPort {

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
        return List.of("prepare", "upload", "publish");
    }

    @Override
    public StepResult execute(StepContext context) {
        if ("publish".equals(context.step().action())) {
            String extId = "loopback-" + context.publication().id();
            return StepResult.Done.published(extId, null, extId, "https://x.com/loopback/status/" + extId);
        }
        return StepResult.Done.of(context.step().action() + "-ok");
    }
}
