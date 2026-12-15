package com.accessflow.request;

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

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccessRequestRepository extends JpaRepository<AccessRequest, UUID>, JpaSpecificationExecutor<AccessRequest> {

    @Override
    @EntityGraph(attributePaths = {"requester", "resource", "resource.owner", "reviewer"})
    Page<AccessRequest> findAll(Specification<AccessRequest> spec, Pageable pageable);

    /**
     * Locks only the request row so that concurrent decisions on the same request are serialized:
     * the second decision waits, then sees the terminal state and fails cleanly.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AccessRequest r where r.id = :id")
    Optional<AccessRequest> findByIdForUpdate(@Param("id") UUID id);

    @Query("""
            select count(r) > 0 from AccessRequest r
            where r.requester.id = :requesterId and r.resource.id = :resourceId and r.status = 'PENDING'
            """)
    boolean existsPending(@Param("requesterId") UUID requesterId, @Param("resourceId") UUID resourceId);

    @Query("select r from AccessRequest r where r.requester.id = :userId and r.resource.id in :resourceIds and r.status = 'PENDING'")
    List<AccessRequest> findPendingForUserAndResources(@Param("userId") UUID userId,
                                                        @Param("resourceIds") Collection<UUID> resourceIds);

    @Query("select r from AccessRequest r join fetch r.requester where r.resource.id = :resourceId and r.status = 'PENDING'")
    List<AccessRequest> findPendingByResource(@Param("resourceId") UUID resourceId);
}
