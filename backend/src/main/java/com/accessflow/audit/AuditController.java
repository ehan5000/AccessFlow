package com.accessflow.audit;

import com.accessflow.common.api.PageResponse;
import com.accessflow.common.csv.CsvResponses;
import com.accessflow.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Read-only access to the audit log. There are intentionally no POST/PUT/PATCH/DELETE mappings:
 * audit records are only ever created as a side effect of the operations they describe.
 */
@RestController
@RequestMapping("/api/v1/audit-events")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Audit log", description = "Append-only security audit trail (administrators only)")
public class AuditController {

    private final AuditQueryService queryService;
    private final Clock clock;

    public AuditController(AuditQueryService queryService, Clock clock) {
        this.queryService = queryService;
        this.clock = clock;
    }

    @GetMapping
    @Operation(summary = "Search the audit log", description = "Sortable by occurredAt, action, actorEmail.")
    public PageResponse<AuditEventResponse> search(
            @RequestParam(required = false) AuditCategory category,
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) AuditOutcome outcome,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) UUID resourceId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) String sort) {
        return queryService.search(new AuditQuery(category, action, outcome, actorId, resourceId, search, from, to),
                page, size, sort);
    }

    @GetMapping(value = "/export", produces = "text/csv")
    @Operation(summary = "Export matching audit events as CSV (the export itself is audited)")
    public ResponseEntity<byte[]> export(
            @Parameter(hidden = true) AuthenticatedUser user,
            @RequestParam(required = false) AuditCategory category,
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) AuditOutcome outcome,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        AuditQuery query = new AuditQuery(category, action, outcome, null, null, search, from, to);
        return CsvResponses.attachment("accessflow-audit", queryService.exportCsv(query, user), clock);
    }
}
