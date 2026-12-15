package com.accessflow.grant;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEntry;
import com.accessflow.audit.AuditService;
import com.accessflow.common.api.PageQuery;
import com.accessflow.common.api.PageResponse;
import com.accessflow.common.csv.CsvResponses;
import com.accessflow.common.csv.CsvWriter;
import com.accessflow.common.domain.Versions;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.common.text.Timestamps;
import com.accessflow.grant.GrantDtos.GrantQuery;
import com.accessflow.grant.GrantDtos.GrantResponse;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.ResourceArchivedEvent;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import com.accessflow.user.UserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class GrantService {

    private static final Map<String, String> SORTABLE = Map.of(
            "grantedAt", "grantedAt", "expiresAt", "expiresAt", "status", "status", "permissionLevel", "permissionLevel");

    private final AccessGrantRepository grants;
    private final UserRepository users;
    private final AuditService audit;
    private final Clock clock;

    public GrantService(AccessGrantRepository grants, UserRepository users, AuditService audit, Clock clock) {
        this.grants = grants;
        this.users = users;
        this.audit = audit;
        this.clock = clock;
    }

    /** What the user can currently do on a resource, if anything. */
    @Transactional(readOnly = true)
    public Optional<AccessGrant> effectiveGrant(UUID userId, UUID resourceId) {
        Instant now = clock.instant();
        return grants.findActive(userId, resourceId).filter(g -> g.isEffective(now));
    }

    @Transactional(readOnly = true)
    public List<AccessGrant> activeGrantsFor(UUID userId, Collection<UUID> resourceIds) {
        if (resourceIds.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        return grants.findActiveForUserAndResources(userId, resourceIds).stream().filter(g -> g.isEffective(now)).toList();
    }

    /**
     * Creates the grant for an approved request. Must run inside the approval transaction.
     *
     * <ul>
     *   <li>An existing effective grant at the same or a higher level makes the approval a
     *       duplicate, which is rejected (and the whole approval rolls back).</li>
     *   <li>An existing lower-level grant is SUPERSEDED by the new one (an upgrade).</li>
     *   <li>An existing grant past its expiry that the job has not processed yet is EXPIRED first.</li>
     * </ul>
     * The existing grant row is locked for the decision, and the partial unique index on
     * (user, resource) WHERE status = 'ACTIVE' is the final guarantee against duplicates.
     */
    @Transactional
    public AccessGrant grantFromApprovedRequest(User user, ProtectedResource resource, PermissionLevel level,
                                                Integer durationDays, UUID requestId, User approver) {
        Instant now = clock.instant();
        Optional<AccessGrant> existing = grants.findActiveForUpdate(user.getId(), resource.getId());
        if (existing.isPresent()) {
            AccessGrant current = existing.get();
            if (current.isEffective(now) && current.getPermissionLevel().covers(level)) {
                throw ApiException.conflict(ErrorCode.DUPLICATE_GRANT, user.getFullName() + " already has "
                        + current.getPermissionLevel() + " access to " + resource.getName() + ".");
            }
            boolean lapsed = !current.isEffective(now);
            var before = current.snapshot();
            current.end(lapsed ? GrantStatus.EXPIRED : GrantStatus.SUPERSEDED, lapsed ? null : approver,
                    lapsed ? "Time limit reached" : "Superseded by " + level + " access (request " + requestId + ")", now);
            grants.flush();
            audit.record(AuditEntry.of(lapsed ? AuditAction.GRANT_EXPIRED : AuditAction.GRANT_SUPERSEDED)
                    .actor(approver.getId(), approver.getEmail()).entity("Grant", current.getId()).resource(resource.getId())
                    .summary(user.getEmail() + "'s " + current.getPermissionLevel() + " access to " + resource.getName()
                            + (lapsed ? " expired" : " was superseded by " + level))
                    .before(before).after(current.snapshot()));
        }
        Instant expiresAt = durationDays == null ? null : now.plus(Duration.ofDays(durationDays));
        AccessGrant grant = grants.saveAndFlush(new AccessGrant(user, resource, level, requestId, approver, now, expiresAt));
        audit.record(AuditEntry.of(AuditAction.GRANT_CREATED)
                .actor(approver.getId(), approver.getEmail()).entity("Grant", grant.getId()).resource(resource.getId())
                .summary(approver.getEmail() + " granted " + user.getEmail() + " " + level + " access to " + resource.getName()
                        + (expiresAt == null ? "" : " until " + Timestamps.readable(expiresAt)))
                .after(grant.snapshot()));
        return grant;
    }

    @Transactional(readOnly = true)
    public PageResponse<GrantResponse> search(GrantQuery query, AuthenticatedUser actor, int page, int size, String sort) {
        Instant now = clock.instant();
        var pageable = PageQuery.of(page, size, sort, SORTABLE, Sort.by(Sort.Direction.DESC, "grantedAt"));
        return PageResponse.of(grants.findAll(specification(query, actor, now), pageable), g -> GrantResponse.from(g, now));
    }

    @Transactional(readOnly = true)
    public GrantResponse get(UUID id, AuthenticatedUser actor) {
        AccessGrant grant = find(id);
        boolean visible = actor.isAdmin() || grant.getUser().getId().equals(actor.id())
                || grant.getResource().getOwner().getId().equals(actor.id());
        if (!visible) {
            throw ApiException.notFound("Grant", id);
        }
        return GrantResponse.from(grant, clock.instant());
    }

    @Transactional
    public GrantResponse revoke(UUID id, GrantDtos.RevokeRequest request, AuthenticatedUser actor) {
        AccessGrant grant = find(id);
        boolean owner = grant.getResource().getOwner().getId().equals(actor.id());
        if (!actor.isAdmin() && !owner) {
            audit.recordIndependently(AuditEntry.of(AuditAction.ACCESS_DENIED).failure()
                    .actor(actor.id(), actor.email()).entity("Grant", id).resource(grant.getResource().getId())
                    .summary(actor.email() + " attempted to revoke a grant on " + grant.getResource().getName()
                            + " without being its owner"));
            throw new ApiException(ErrorCode.NOT_RESOURCE_APPROVER,
                    "Only the resource owner or an administrator can revoke this grant.");
        }
        Versions.requireMatch(grant, request.version(), "Grant");
        var before = grant.snapshot();
        User revoker = users.getReferenceById(actor.id());
        grant.end(GrantStatus.REVOKED, revoker, request.reason().trim(), clock.instant());
        grants.flush();
        audit.record(AuditEntry.of(AuditAction.GRANT_REVOKED)
                .actor(actor.id(), actor.email()).entity("Grant", grant.getId()).resource(grant.getResource().getId())
                .summary(actor.email() + " revoked " + grant.getUser().getEmail() + "'s " + grant.getPermissionLevel()
                        + " access to " + grant.getResource().getName())
                .before(before).after(grant.snapshot()));
        return GrantResponse.from(grant, clock.instant());
    }

    /**
     * Expires one batch of grants whose time limit has passed.
     *
     * @return the number of grants expired; callers loop until it is smaller than the batch size
     */
    @Transactional
    public int expireDueGrants(int batchSize) {
        Instant now = clock.instant();
        List<UUID> due = grants.lockDueForExpiry(now, batchSize);
        if (due.isEmpty()) {
            return 0;
        }
        for (AccessGrant grant : grants.findByIdIn(due)) {
            var before = grant.snapshot();
            grant.end(GrantStatus.EXPIRED, null, "Time limit reached", now);
            audit.record(AuditEntry.of(AuditAction.GRANT_EXPIRED).systemActor()
                    .entity("Grant", grant.getId()).resource(grant.getResource().getId())
                    .summary(grant.getUser().getEmail() + "'s " + grant.getPermissionLevel() + " access to "
                            + grant.getResource().getName() + " expired")
                    .before(before).after(grant.snapshot()));
        }
        return due.size();
    }

    /** Runs inside the archiving transaction (synchronous listener): revoke every live grant. */
    @EventListener
    @Transactional
    public void onResourceArchived(ResourceArchivedEvent event) {
        Instant now = clock.instant();
        User actor = users.getReferenceById(event.actorId());
        for (AccessGrant grant : grants.findActiveByResource(event.resourceId())) {
            var before = grant.snapshot();
            grant.end(GrantStatus.REVOKED, actor, "Resource archived", now);
            audit.record(AuditEntry.of(AuditAction.GRANT_REVOKED)
                    .actor(event.actorId(), event.actorEmail()).entity("Grant", grant.getId()).resource(event.resourceId())
                    .summary(grant.getUser().getEmail() + "'s access to " + event.resourceName()
                            + " was revoked because the resource was archived")
                    .before(before).after(grant.snapshot()));
        }
    }

    @Transactional(readOnly = true)
    public String exportCsv(GrantQuery query, AuthenticatedUser actor) {
        Instant now = clock.instant();
        List<AccessGrant> rows = grants.findAll(specification(query, actor, now),
                PageRequest.of(0, CsvResponses.MAX_EXPORT_ROWS, Sort.by(Sort.Direction.DESC, "grantedAt"))).getContent();
        return CsvWriter.write(
                List.of("grant_id", "user", "email", "department", "resource", "resource_type", "sensitivity",
                        "permission", "status", "granted_by", "granted_at", "expires_at", "ended_at", "end_reason"),
                rows,
                g -> List.of(g.getId(), g.getUser().getFullName(), g.getUser().getEmail(), g.getUser().getDepartment(),
                        g.getResource().getName(), g.getResource().getType(), g.getResource().getSensitivity(),
                        g.getPermissionLevel(), g.getStatus(), g.getGrantedBy().getEmail(), g.getGrantedAt(),
                        orEmpty(g.getExpiresAt()), orEmpty(g.getEndedAt()), orEmpty(g.getEndReason())));
    }

    private AccessGrant find(UUID id) {
        return grants.findById(id).orElseThrow(() -> ApiException.notFound("Grant", id));
    }

    /** Row-level visibility: employees see their own grants, approvers the grants on resources they own. */
    static Specification<AccessGrant> specification(GrantQuery q, AuthenticatedUser actor, Instant now) {
        return (root, cq, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (q.mine() || actor.role() == Role.EMPLOYEE) {
                p.add(cb.equal(root.get("user").get("id"), actor.id()));
            } else if (actor.role() == Role.APPROVER) {
                p.add(cb.equal(root.get("resource").get("owner").get("id"), actor.id()));
            }
            if (q.status() != null) {
                p.add(cb.equal(root.get("status"), q.status()));
            }
            if (q.resourceId() != null) {
                p.add(cb.equal(root.get("resource").get("id"), q.resourceId()));
            }
            if (q.userId() != null) {
                p.add(cb.equal(root.get("user").get("id"), q.userId()));
            }
            if (q.permissionLevel() != null) {
                p.add(cb.equal(root.get("permissionLevel"), q.permissionLevel()));
            }
            if (q.expiringWithinDays() != null) {
                p.add(cb.equal(root.get("status"), GrantStatus.ACTIVE));
                p.add(cb.isNotNull(root.get("expiresAt")));
                p.add(cb.lessThanOrEqualTo(root.get("expiresAt"), now.plus(Duration.ofDays(q.expiringWithinDays()))));
            }
            if (q.search() != null && !q.search().isBlank()) {
                String pattern = "%" + q.search().trim().toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.get("user").get("fullName")), pattern, '\\'),
                        cb.like(cb.lower(root.get("user").get("email")), pattern, '\\'),
                        cb.like(cb.lower(root.get("resource").get("name")), pattern, '\\')));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    private static Object orEmpty(Object value) {
        return value == null ? "" : value;
    }
}
