package com.accessflow.audit;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Deliberately extends {@link Repository} rather than {@code JpaRepository}: the audit log
 * exposes no delete or bulk-update operations, so they cannot be called by mistake.
 */
public interface AuditEventRepository extends Repository<AuditEvent, Long>, JpaSpecificationExecutor<AuditEvent> {

    AuditEvent save(AuditEvent event);

    long count();

    @Query("select e from AuditEvent e order by e.occurredAt desc, e.id desc")
    List<AuditEvent> findRecent(Pageable pageable);

    @Query("""
            select e from AuditEvent e
            where e.actorId = :userId or e.resourceId in :resourceIds
            order by e.occurredAt desc, e.id desc
            """)
    List<AuditEvent> findRecentForScope(@Param("userId") UUID userId,
                                        @Param("resourceIds") Collection<UUID> resourceIds,
                                        Pageable pageable);
}
