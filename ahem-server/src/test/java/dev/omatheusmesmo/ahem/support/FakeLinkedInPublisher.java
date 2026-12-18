package dev.omatheusmesmo.ahem.support;

import java.util.List;
import java.util.Set;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

/**
 * Test-only LinkedIn publisher used to verify mandatory approval and daily cap guardrails.
 */
@ApplicationScoped
@Priority(1)
public class FakeLinkedInPublisher implements PublisherPort {

    @Override
    public Network network() {
        return Network.LINKEDIN;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.LINKEDIN_DOCUMENT);
    }

    @Override
    public List<String> plan(Publication publication) {
        return List.of("init-doc", "upload-doc", "create-post");
    }

    @Override
    public StepResult execute(StepContext context) {
        if ("create-post".equals(context.step().action())) {
            String urn = "urn:li:share:" + context.publication().id();
            return StepResult.Done.published(urn, null, urn, "https://www.linkedin.com/feed/update/" + urn);
        }
        return StepResult.Done.of(context.step().action() + "-ok");
    }
}
