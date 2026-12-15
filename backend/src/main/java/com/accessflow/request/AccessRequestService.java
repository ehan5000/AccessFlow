package com.accessflow.request;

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
import com.accessflow.grant.AccessGrant;
import com.accessflow.grant.GrantService;
import com.accessflow.request.AccessRequestDtos.AccessRequestResponse;
import com.accessflow.request.AccessRequestDtos.DecisionRequest;
import com.accessflow.request.AccessRequestDtos.RequestQuery;
import com.accessflow.request.AccessRequestDtos.Scope;
import com.accessflow.request.AccessRequestDtos.SubmitRequest;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.ResourceArchivedEvent;
import com.accessflow.resource.ResourceService;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The access-request workflow: submission with policy checks, review decisions, cancellation,
 * and the queries behind "My requests" and the approval queue.
 */
@Service
public class AccessRequestService {

    private static final Map<String, String> SORTABLE = Map.of(
            "createdAt", "createdAt", "decidedAt", "decidedAt", "status", "status", "permissionLevel", "permissionLevel");

    private final AccessRequestRepository requests;
    private final ResourceService resources;
    private final GrantService grants;
    private final UserRepository users;
    private final AuditService audit;
    private final Clock clock;

    public AccessRequestService(AccessRequestRepository requests, ResourceService resources, GrantService grants,
                                UserRepository users, AuditService audit, Clock clock) {
        this.requests = requests;
        this.resources = resources;
        this.grants = grants;
        this.users = users;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public AccessRequestResponse submit(SubmitRequest command, AuthenticatedUser actor) {
        ProtectedResource resource = resources.find(command.resourceId());
        if (resource.isArchived()) {
            throw ApiException.conflict(ErrorCode.RESOURCE_ARCHIVED, "This resource has been archived and cannot be requested.");
        }
        enforceDurationPolicy(resource, command.durationDays());

        Optional<AccessGrant> current = grants.effectiveGrant(actor.id(), resource.getId());
        if (current.isPresent() && current.get().getPermissionLevel().covers(command.permissionLevel())) {
            throw ApiException.conflict(ErrorCode.DUPLICATE_GRANT, "You already have " + current.get().getPermissionLevel()
                    + " access to " + resource.getName() + ".");
        }
        if (requests.existsPending(actor.id(), resource.getId())) {
            throw ApiException.conflict(ErrorCode.DUPLICATE_PENDING_REQUEST,
                    "You already have a pending request for " + resource.getName() + ". Cancel it before submitting another.");
        }

        User requester = users.findById(actor.id()).orElseThrow(() -> ApiException.notFound("User", actor.id()));
        // saveAndFlush surfaces a unique-index violation here if a concurrent duplicate slipped past the check above.
        AccessRequest request = requests.saveAndFlush(new AccessRequest(requester, resource, command.permissionLevel(),
                command.justification(), command.durationDays(), clock.instant()));
        audit.record(AuditEntry.of(AuditAction.REQUEST_SUBMITTED)
                .actor(actor.id(), actor.email()).entity("AccessRequest", request.getId()).resource(resource.getId())
                .summary(actor.email() + " requested " + command.permissionLevel() + " access to " + resource.getName()
                        + (command.durationDays() == null ? "" : " for " + command.durationDays() + " days"))
                .after(request.snapshot()));
        return AccessRequestResponse.from(request, actor);
    }

    @Transactional
    public AccessRequestResponse approve(UUID id, DecisionRequest decision, AuthenticatedUser actor) {
        AccessRequest request = lockForDecision(id, actor, "approve");
        Versions.requireMatch(request, decision.version(), "Access request");
        if (request.getResource().isArchived()) {
            throw ApiException.conflict(ErrorCode.RESOURCE_ARCHIVED, "The resource has been archived.");
        }
        var before = request.snapshot();
        User reviewer = reviewer(actor);
        request.approve(reviewer, decision.comment(), clock.instant());
        AccessGrant grant = grants.grantFromApprovedRequest(request.getRequester(), request.getResource(),
                request.getPermissionLevel(), request.getDurationDays(), request.getId(), reviewer);
        requests.flush();
        audit.record(AuditEntry.of(AuditAction.REQUEST_APPROVED)
                .actor(actor.id(), actor.email()).entity("AccessRequest", request.getId())
                .resource(request.getResource().getId())
                .summary(actor.email() + " approved " + request.getRequester().getEmail() + "'s request for "
                        + request.getPermissionLevel() + " access to " + request.getResource().getName()
                        + " (grant " + grant.getId() + ")")
                .before(before).after(request.snapshot()));
        return AccessRequestResponse.from(request, actor);
    }

    @Transactional
    public AccessRequestResponse reject(UUID id, DecisionRequest decision, AuthenticatedUser actor) {
        if (decision.comment() == null || decision.comment().isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "A comment explaining the rejection is required.");
        }
        AccessRequest request = lockForDecision(id, actor, "reject");
        Versions.requireMatch(request, decision.version(), "Access request");
        var before = request.snapshot();
        request.reject(reviewer(actor), decision.comment(), clock.instant());
        requests.flush();
        audit.record(AuditEntry.of(AuditAction.REQUEST_REJECTED)
                .actor(actor.id(), actor.email()).entity("AccessRequest", request.getId())
                .resource(request.getResource().getId())
                .summary(actor.email() + " rejected " + request.getRequester().getEmail() + "'s request for "
                        + request.getPermissionLevel() + " access to " + request.getResource().getName())
                .before(before).after(request.snapshot()));
        return AccessRequestResponse.from(request, actor);
    }

    @Transactional
    public AccessRequestResponse cancel(UUID id, Long expectedVersion, AuthenticatedUser actor) {
        AccessRequest request = requests.findByIdForUpdate(id).orElseThrow(() -> ApiException.notFound("Access request", id));
        if (!request.getRequester().getId().equals(actor.id())) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "Only the requester can cancel a request.");
        }
        Versions.requireMatch(request, expectedVersion, "Access request");
        var before = request.snapshot();
        request.cancel("Cancelled by requester", clock.instant());
        requests.flush();
        audit.record(AuditEntry.of(AuditAction.REQUEST_CANCELLED)
                .actor(actor.id(), actor.email()).entity("AccessRequest", request.getId())
                .resource(request.getResource().getId())
                .summary(actor.email() + " cancelled their request for " + request.getResource().getName())
                .before(before).after(request.snapshot()));
        return AccessRequestResponse.from(request, actor);
    }

    @Transactional(readOnly = true)
    public AccessRequestResponse get(UUID id, AuthenticatedUser actor) {
        AccessRequest request = requests.findById(id).orElseThrow(() -> ApiException.notFound("Access request", id));
        boolean visible = request.getRequester().getId().equals(actor.id()) || actor.isAdmin()
                || request.getResource().getOwner().getId().equals(actor.id());
        if (!visible) {
            // 404 rather than 403: do not confirm that someone else's request exists.
            throw ApiException.notFound("Access request", id);
        }
        return AccessRequestResponse.from(request, actor);
    }

    @Transactional(readOnly = true)
    public PageResponse<AccessRequestResponse> search(RequestQuery query, AuthenticatedUser actor, int page, int size,
                                                      String sort) {
        var pageable = PageQuery.of(page, size, sort, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"));
        return PageResponse.of(requests.findAll(specification(query, actor), pageable),
                r -> AccessRequestResponse.from(r, actor));
    }

    @Transactional(readOnly = true)
    public String exportCsv(RequestQuery query, AuthenticatedUser actor) {
        List<AccessRequest> rows = requests.findAll(specification(query, actor),
                PageRequest.of(0, CsvResponses.MAX_EXPORT_ROWS, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();
        return CsvWriter.write(
                List.of("request_id", "requester", "email", "department", "resource", "permission", "duration_days",
                        "status", "justification", "reviewer", "review_comment", "submitted_at", "decided_at"),
                rows,
                r -> List.of(r.getId(), r.getRequester().getFullName(), r.getRequester().getEmail(),
                        r.getRequester().getDepartment(), r.getResource().getName(), r.getPermissionLevel(),
                        orEmpty(r.getDurationDays()), r.getStatus(), r.getJustification(),
                        r.getReviewer() == null ? "" : r.getReviewer().getEmail(), orEmpty(r.getReviewComment()),
                        r.getCreatedAt(), orEmpty(r.getDecidedAt())));
    }

    /** Runs inside the archiving transaction: open requests for an archived resource can never be granted. */
    @EventListener
    @Transactional
    public void onResourceArchived(ResourceArchivedEvent event) {
        Instant now = clock.instant();
        for (AccessRequest request : requests.findPendingByResource(event.resourceId())) {
            var before = request.snapshot();
            request.cancel("Resource archived", now);
            audit.record(AuditEntry.of(AuditAction.REQUEST_CANCELLED)
                    .actor(event.actorId(), event.actorEmail()).entity("AccessRequest", request.getId())
                    .resource(event.resourceId())
                    .summary(request.getRequester().getEmail() + "'s pending request for " + event.resourceName()
                            + " was cancelled because the resource was archived")
                    .before(before).after(request.snapshot()));
        }
    }

    /**
     * Loads and row-locks the request, then checks the actor may decide it. A denied attempt is
     * audited in its own transaction so it survives the rollback caused by the exception.
     */
    private AccessRequest lockForDecision(UUID id, AuthenticatedUser actor, String verb) {
        AccessRequest request = requests.findByIdForUpdate(id).orElseThrow(() -> ApiException.notFound("Access request", id));
        Optional<ErrorCode> denial = ReviewPolicy.denialReason(actor, request.getRequester().getId(),
                request.getResource().getOwner().getId());
        if (denial.isPresent()) {
            ErrorCode code = denial.get();
            audit.recordIndependently(AuditEntry.of(AuditAction.ACCESS_DENIED).failure()
                    .actor(actor.id(), actor.email()).entity("AccessRequest", id).resource(request.getResource().getId())
                    .summary(actor.email() + " attempted to " + verb + " request " + id + " for "
                            + request.getResource().getName() + ": " + code));
            String message = code == ErrorCode.SELF_APPROVAL_FORBIDDEN
                    ? "You cannot review your own access request."
                    : "Only the owner of " + request.getResource().getName() + " or an administrator can review this request.";
            throw new ApiException(code, message);
        }
        return request;
    }

    private User reviewer(AuthenticatedUser actor) {
        return users.findById(actor.id()).orElseThrow(() -> ApiException.notFound("User", actor.id()));
    }

    static void enforceDurationPolicy(ProtectedResource resource, Integer durationDays) {
        Integer max = resource.getMaxGrantDays();
        if (max == null) {
            return;
        }
        if (durationDays == null) {
            throw ApiException.policy(resource.getName() + " requires time-limited access: choose a duration of at most "
                    + max + " days.");
        }
        if (durationDays > max) {
            throw ApiException.policy(resource.getName() + " allows access for at most " + max + " days.");
        }
    }

    static Specification<AccessRequest> specification(RequestQuery q, AuthenticatedUser actor) {
        Scope scope = q.scope() == null ? Scope.MINE : q.scope();
        if (scope == Scope.REVIEW && actor.role() == Role.EMPLOYEE) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "Only approvers and administrators have a review queue.");
        }
        return (root, cq, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (scope == Scope.MINE) {
                p.add(cb.equal(root.get("requester").get("id"), actor.id()));
            } else {
                p.add(cb.notEqual(root.get("requester").get("id"), actor.id()));
                if (actor.role() != Role.ADMIN) {
                    p.add(cb.equal(root.get("resource").get("owner").get("id"), actor.id()));
                }
            }
            if (q.status() != null) {
                p.add(cb.equal(root.get("status"), q.status()));
            }
            if (q.resourceId() != null) {
                p.add(cb.equal(root.get("resource").get("id"), q.resourceId()));
            }
            if (q.permissionLevel() != null) {
                p.add(cb.equal(root.get("permissionLevel"), q.permissionLevel()));
            }
            if (q.from() != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("createdAt"), q.from()));
            }
            if (q.to() != null) {
                p.add(cb.lessThan(root.get("createdAt"), q.to()));
            }
            if (q.search() != null && !q.search().isBlank()) {
                String pattern = "%" + q.search().trim().toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.get("requester").get("fullName")), pattern, '\\'),
                        cb.like(cb.lower(root.get("requester").get("email")), pattern, '\\'),
                        cb.like(cb.lower(root.get("resource").get("name")), pattern, '\\'),
                        cb.like(cb.lower(root.get("justification")), pattern, '\\')));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    private static Object orEmpty(Object value) {
        return value == null ? "" : value;
    }
}
