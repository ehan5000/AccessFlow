package com.accessflow.resource;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ResourceRepository extends JpaRepository<ProtectedResource, UUID>, JpaSpecificationExecutor<ProtectedResource> {

    /** Owner is always rendered with a resource, so fetch it in the same query (avoids N+1). */
    @Override
    @EntityGraph(attributePaths = "owner")
    Page<ProtectedResource> findAll(Specification<ProtectedResource> spec, Pageable pageable);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    @Query("select r.id from ProtectedResource r where r.owner.id = :ownerId")
    List<UUID> findIdsByOwner(@Param("ownerId") UUID ownerId);

    long countByArchivedAtIsNull();
}
