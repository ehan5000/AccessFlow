package com.accessflow.resource;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEntry;
import com.accessflow.audit.AuditService;
import com.accessflow.common.api.PageQuery;
import com.accessflow.common.api.PageResponse;
import com.accessflow.common.domain.Versions;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.resource.ResourceDtos.ResourceRequest;
import com.accessflow.resource.ResourceDtos.ResourceResponse;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import com.accessflow.user.UserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class ResourceService {

    private static final Map<String, String> SORTABLE = Map.of(
            "name", "name", "type", "type", "sensitivity", "sensitivity", "createdAt", "createdAt", "updatedAt", "updatedAt");

    private final ResourceRepository resources;
    private final UserRepository users;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ResourceService(ResourceRepository resources, UserRepository users, AuditService audit,
                           ApplicationEventPublisher events, Clock clock) {
        this.resources = resources;
        this.users = users;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    public record SearchCriteria(String search, ResourceType type, Sensitivity sensitivity, UUID ownerId,
                                 boolean includeArchived) {
    }

    @Transactional(readOnly = true)
    public PageResponse<ResourceResponse> search(SearchCriteria criteria, int page, int size, String sort) {
        return PageResponse.of(searchEntities(criteria, PageQuery.of(page, size, sort, SORTABLE, Sort.by("name"))),
                ResourceResponse::from);
    }

    /** Exposed for read models (such as the catalog) that enrich resources with per-user data. */
    @Transactional(readOnly = true)
    public Page<ProtectedResource> searchEntities(SearchCriteria criteria, Pageable pageable) {
        return resources.findAll(specification(criteria), pageable);
    }

    @Transactional(readOnly = true)
    public ResourceResponse get(UUID id) {
        return ResourceResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public ProtectedResource find(UUID id) {
        return resources.findById(id).orElseThrow(() -> ApiException.notFound("Resource", id));
    }

    @Transactional(readOnly = true)
    public List<UUID> idsOwnedBy(UUID ownerId) {
        return resources.findIdsByOwner(ownerId);
    }

    @Transactional
    public ResourceResponse create(ResourceRequest request, AuthenticatedUser actor) {
        if (resources.existsByNameIgnoreCase(request.name().trim())) {
            throw ApiException.conflict(ErrorCode.RESOURCE_NAME_TAKEN, "A resource with that name already exists.");
        }
        ProtectedResource resource = resources.save(new ProtectedResource(request.name(), request.type(),
                request.description(), request.sensitivity(), approver(request.ownerId()), request.maxGrantDays(),
                clock.instant()));
        audit.record(AuditEntry.of(AuditAction.RESOURCE_CREATED)
                .actor(actor.id(), actor.email()).entity("Resource", resource.getId()).resource(resource.getId())
                .summary(actor.email() + " registered resource " + resource.getName())
                .after(resource.snapshot()));
        return ResourceResponse.from(resource);
    }

    @Transactional
    public ResourceResponse update(UUID id, ResourceRequest request, AuthenticatedUser actor) {
        ProtectedResource resource = find(id);
        Versions.requireMatch(resource, request.version(), "Resource");
        if (resource.isArchived()) {
            throw ApiException.conflict(ErrorCode.RESOURCE_ARCHIVED, "Archived resources cannot be modified.");
        }
        if (resources.existsByNameIgnoreCaseAndIdNot(request.name().trim(), id)) {
            throw ApiException.conflict(ErrorCode.RESOURCE_NAME_TAKEN, "A resource with that name already exists.");
        }
        Map<String, Object> before = resource.snapshot();
        resource.update(request.name(), request.type(), request.description(), request.sensitivity(),
                approver(request.ownerId()), request.maxGrantDays(), clock.instant());
        resources.flush();
        audit.record(AuditEntry.of(AuditAction.RESOURCE_UPDATED)
                .actor(actor.id(), actor.email()).entity("Resource", resource.getId()).resource(resource.getId())
                .summary(actor.email() + " updated resource " + resource.getName())
                .before(before).after(resource.snapshot()));
        return ResourceResponse.from(resource);
    }

    /**
     * Archives a resource. Listeners revoke its active grants and cancel its pending requests in
     * this same transaction, so either everything happens or nothing does.
     */
    @Transactional
    public ResourceResponse archive(UUID id, Long expectedVersion, AuthenticatedUser actor) {
        ProtectedResource resource = find(id);
        Versions.requireMatch(resource, expectedVersion, "Resource");
        if (resource.isArchived()) {
            throw ApiException.conflict(ErrorCode.RESOURCE_ARCHIVED, "Resource is already archived.");
        }
        Map<String, Object> before = resource.snapshot();
        resource.archive(clock.instant());
        resources.flush();
        audit.record(AuditEntry.of(AuditAction.RESOURCE_ARCHIVED)
                .actor(actor.id(), actor.email()).entity("Resource", resource.getId()).resource(resource.getId())
                .summary(actor.email() + " archived resource " + resource.getName())
                .before(before).after(resource.snapshot()));
        events.publishEvent(new ResourceArchivedEvent(resource.getId(), resource.getName(), actor.id(), actor.email()));
        return ResourceResponse.from(resource);
    }

    private User approver(UUID ownerId) {
        User owner = users.findById(ownerId).orElseThrow(() -> ApiException.notFound("User", ownerId));
        if (!owner.getRole().atLeast(Role.APPROVER) || !owner.isEnabled()) {
            throw ApiException.policy("A resource owner must be an active approver or administrator.");
        }
        return owner;
    }

    private static Specification<ProtectedResource> specification(SearchCriteria c) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!c.includeArchived()) {
                predicates.add(cb.isNull(root.get("archivedAt")));
            }
            if (c.type() != null) {
                predicates.add(cb.equal(root.get("type"), c.type()));
            }
            if (c.sensitivity() != null) {
                predicates.add(cb.equal(root.get("sensitivity"), c.sensitivity()));
            }
            if (c.ownerId() != null) {
                predicates.add(cb.equal(root.get("owner").get("id"), c.ownerId()));
            }
            if (c.search() != null && !c.search().isBlank()) {
                String pattern = "%" + c.search().trim().toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                predicates.add(cb.or(cb.like(cb.lower(root.get("name")), pattern, '\\'),
                        cb.like(cb.lower(root.get("description")), pattern, '\\')));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

}
