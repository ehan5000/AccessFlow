package com.accessflow.audit;

import com.accessflow.common.api.PageQuery;
import com.accessflow.common.api.PageResponse;
import com.accessflow.common.csv.CsvResponses;
import com.accessflow.common.csv.CsvWriter;
import com.accessflow.security.AuthenticatedUser;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class AuditQueryService {

    private static final Map<String, String> SORTABLE = Map.of(
            "occurredAt", "occurredAt", "action", "action", "actorEmail", "actorEmail");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "occurredAt").and(Sort.by(Sort.Direction.DESC, "id"));

    private final AuditEventRepository repository;
    private final AuditService auditService;

    public AuditQueryService(AuditEventRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditEventResponse> search(AuditQuery query, int page, int size, String sort) {
        Pageable pageable = PageQuery.of(page, size, sort, SORTABLE, DEFAULT_SORT);
        return PageResponse.of(repository.findAll(query.toSpecification(), pageable), AuditEventResponse::from);
    }

    /** Builds the CSV and records who exported what; bulk extraction of the log is itself security-relevant. */
    public String exportCsv(AuditQuery query, AuthenticatedUser user) {
        List<AuditEvent> events = repository.findAll(query.toSpecification(),
                PageRequest.of(0, CsvResponses.MAX_EXPORT_ROWS, DEFAULT_SORT)).getContent();
        String csv = CsvWriter.write(
                List.of("id", "occurred_at", "actor", "action", "category", "outcome", "entity_type", "entity_id",
                        "resource_id", "summary", "ip_address", "request_id"),
                events,
                e -> List.of(e.getId(), e.getOccurredAt(), nullSafe(e.getActorEmail()), e.getAction(),
                        e.getAction().category(), e.getOutcome(), nullSafe(e.getEntityType()), nullSafe(e.getEntityId()),
                        nullSafe(e.getResourceId()), e.getSummary(), nullSafe(e.getIpAddress()), nullSafe(e.getRequestId())));
        auditService.recordIndependently(AuditEntry.of(AuditAction.AUDIT_LOG_EXPORTED)
                .actor(user.id(), user.email())
                .summary(user.email() + " exported " + events.size() + " audit events"));
        return csv;
    }

    private static Object nullSafe(Object value) {
        return value == null ? "" : value;
    }
}
