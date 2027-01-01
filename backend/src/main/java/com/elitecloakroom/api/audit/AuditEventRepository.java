package com.elitecloakroom.api.audit;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.repository.Repository;

/** Only adds and reads: audit events are never changed. Write them with {@link AuditLog}. */
public interface AuditEventRepository extends Repository<AuditEvent, Long> {

    AuditEvent save(AuditEvent event);

    /** The newest first. */
    List<AuditEvent> findByUserIdOrderByCreatedAtDescIdDesc(UUID userId, Limit limit);
}
