package dev.omatheusmesmo.ahem.application.audit;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.domain.AuditEvent;

/**
 * Copies every audit event to the {@code ahem.audit} log category, so that a copy exists outside the database. The
 * message is constant and every value is an MDC field, which the JSON formatter escapes. Control characters are
 * replaced as well, so that the plain text format of development cannot be given a forged line.
 */
@ApplicationScoped
class AuditLogWriter {

    static final String CATEGORY = "ahem.audit";
    static final String MESSAGE = "audit event";

    private static final Logger LOG = Logger.getLogger(CATEGORY);

    void write(@Observes AuditEvent event) {
        LogFields.of("eventId", event.id())
                .and("actor", orEmpty(event.exportedActor()))
                .and("actorType", orEmpty(event.actorType()))
                .and("actorUserId", orEmpty(event.actorUserId()))
                .and("action", orEmpty(event.action()))
                .and("target", orEmpty(event.target()))
                .and("outcome", orEmpty(event.outcome()))
                .and(LogField.CLIENT_ADDRESS, orEmpty(event.clientAddress()))
                .log(LOG, Level.INFO, MESSAGE);
    }

    private static Object orEmpty(Object value) {
        return value == null ? "" : value;
    }
}
