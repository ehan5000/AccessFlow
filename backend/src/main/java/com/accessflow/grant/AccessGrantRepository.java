package com.accessflow.grant;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccessGrantRepository extends JpaRepository<AccessGrant, UUID>, JpaSpecificationExecutor<AccessGrant> {

    @Override
    @EntityGraph(attributePaths = {"user", "resource", "resource.owner", "grantedBy", "endedBy"})
    Page<AccessGrant> findAll(Specification<AccessGrant> spec, Pageable pageable);

    /** Locks the user's live grant on a resource while a new grant is being decided. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from AccessGrant g where g.user.id = :userId and g.resource.id = :resourceId and g.status = 'ACTIVE'")
    Optional<AccessGrant> findActiveForUpdate(@Param("userId") UUID userId, @Param("resourceId") UUID resourceId);

    @Query("select g from AccessGrant g where g.user.id = :userId and g.resource.id = :resourceId and g.status = 'ACTIVE'")
    Optional<AccessGrant> findActive(@Param("userId") UUID userId, @Param("resourceId") UUID resourceId);

    @Query("select g from AccessGrant g where g.user.id = :userId and g.resource.id in :resourceIds and g.status = 'ACTIVE'")
    List<AccessGrant> findActiveForUserAndResources(@Param("userId") UUID userId,
                                                     @Param("resourceIds") Collection<UUID> resourceIds);

    @Query("select g from AccessGrant g join fetch g.user where g.resource.id = :resourceId and g.status = 'ACTIVE'")
    List<AccessGrant> findActiveByResource(@Param("resourceId") UUID resourceId);

    /**
     * Claims a batch of expired-but-still-active grants. {@code SKIP LOCKED} lets several
     * application instances run the expiry job concurrently without blocking on, or processing,
     * the same rows twice.
     */
    @Query(value = """
            select id from access_grant
            where status = 'ACTIVE' and expires_at is not null and expires_at <= :now
            order by expires_at
            limit :batchSize
            for update skip locked
            """, nativeQuery = true)
    List<UUID> lockDueForExpiry(@Param("now") Instant now, @Param("batchSize") int batchSize);

    @EntityGraph(attributePaths = {"user", "resource"})
    List<AccessGrant> findByIdIn(Collection<UUID> ids);
}
