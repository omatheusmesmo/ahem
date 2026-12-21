package dev.omatheusmesmo.ahem.application.port;

import java.util.List;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.AuditEvent;

public interface AuditEventRepository {

    AuditEvent save(AuditEvent event);

    List<AuditEvent> findAll(PageRequest page);
}
