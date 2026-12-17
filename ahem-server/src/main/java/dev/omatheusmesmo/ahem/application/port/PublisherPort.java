package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Set;

import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

/**
 * Network-specific publishing strategy discovered at build time through CDI {@code @All}.
 */
public interface PublisherPort {

    Network network();

    Set<PublicationFormat> formats();

    List<String> plan(Publication publication);

    StepResult execute(StepContext context);
}
