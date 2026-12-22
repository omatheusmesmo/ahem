package dev.omatheusmesmo.ahem.application.audit;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;
import org.jboss.logging.MDC;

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
        try {
            put("eventId", event.id().toString());
            put("actor", event.exportedActor());
            put("actorType", event.actorType());
            put("actorUserId", event.actorUserId() == null ? null : event.actorUserId().toString());
            put("action", event.action());
            put("target", event.target());
            put("outcome", event.outcome());
            put("clientAddress", event.clientAddress());
            LOG.info(MESSAGE);
        } finally {
            MDC.remove("eventId");
            MDC.remove("actor");
            MDC.remove("actorType");
            MDC.remove("actorUserId");
            MDC.remove("action");
            MDC.remove("target");
            MDC.remove("outcome");
            MDC.remove("clientAddress");
        }
    }

    private static void put(String key, String value) {
        MDC.put(key, value == null ? "" : printable(value));
    }

    static String printable(String value) {
        StringBuilder clean = new StringBuilder(value.length());
        value.codePoints().forEach(point -> clean.appendCodePoint(isLineBreaking(point) ? '?' : point));
        return clean.toString();
    }

    private static boolean isLineBreaking(int point) {
        int type = Character.getType(point);
        return Character.isISOControl(point) || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR || type == Character.FORMAT;
    }
}
