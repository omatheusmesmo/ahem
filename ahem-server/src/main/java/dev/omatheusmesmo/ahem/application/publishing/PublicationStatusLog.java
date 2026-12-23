package dev.omatheusmesmo.ahem.application.publishing;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

/**
 * Writes one line for every status change of a publication, once it is committed.
 */
@ApplicationScoped
class PublicationStatusLog {

    private static final Logger LOG = Logger.getLogger(PublicationStatusLog.class);

    void onSaved(@Observes(during = TransactionPhase.AFTER_SUCCESS) PublicationSaved saved) {
        LogFields.event("publication.status")
                .and(LogField.PUBLICATION_ID, saved.publicationId())
                .and(LogField.ACCOUNT_ID, saved.accountId())
                .and(LogField.OWNER_ID, saved.ownerId())
                .and(LogField.NETWORK, saved.network())
                .and(LogField.FROM_STATUS, saved.from())
                .and(LogField.TO_STATUS, saved.to())
                .and(LogField.REASON, LogText.freeText(saved.reason()))
                .log(LOG, levelOf(saved.to()), "publication status changed");
    }

    private static Level levelOf(PublicationStatus status) {
        return switch (status) {
            case FAILED -> Level.ERROR;
            case NEEDS_ATTENTION -> Level.WARN;
            default -> Level.INFO;
        };
    }
}
