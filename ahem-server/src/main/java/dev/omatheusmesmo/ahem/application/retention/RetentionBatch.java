package dev.omatheusmesmo.ahem.application.retention;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.RetentionRepository;

/**
 * One batch in its own transaction. The audit record of the removal commits with the delete, so no
 * row disappears without a trace.
 */
@ApplicationScoped
public class RetentionBatch {

    static final String AUDIT_ACTION = "RETENTION_PURGE";
    static final String AUDIT_ACTOR = "retention";

    private final RetentionRepository repository;
    private final AuditService audit;

    public RetentionBatch(RetentionRepository repository, AuditService audit) {
        this.repository = repository;
        this.audit = audit;
    }

    @Transactional(TxType.REQUIRES_NEW)
    public int purge(RetentionRule rule, Instant cutoff, Instant now, int limit) {
        int removed = repository.delete(rule, cutoff, now, limit);
        if (removed > 0) {
            audit.recordInCurrentTransaction(AUDIT_ACTOR, "system", AUDIT_ACTION,
                    rule.label() + " removed=" + removed + " before=" + cutoff.truncatedTo(ChronoUnit.SECONDS),
                    "SUCCESS", null);
        }
        return removed;
    }
}
