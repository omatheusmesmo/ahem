package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.domain.Publication;

/**
 * The audit events of an approval given over REST, whichever resource took it.
 */
@ApplicationScoped
class ApprovalAudit {

    private final AuditService audit;
    private final AuditActorResolver actorResolver;
    private final PublicationService publicationService;

    ApprovalAudit(AuditService audit, AuditActorResolver actorResolver, PublicationService publicationService) {
        this.audit = audit;
        this.actorResolver = actorResolver;
        this.publicationService = publicationService;
    }

    void approved(Publication publication) {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        String target = publication.id().toString();
        audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED", target, "SUCCESS",
                actor.clientAddress());
        if (publicationService.approvedImmediately(publication)) {
            audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED_DUE", target, "SUCCESS",
                    actor.clientAddress());
        }
    }
}
