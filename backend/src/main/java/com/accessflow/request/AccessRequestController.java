package com.accessflow.request;

import com.accessflow.common.api.PageResponse;
import com.accessflow.common.csv.CsvResponses;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.request.AccessRequestDtos.AccessRequestResponse;
import com.accessflow.request.AccessRequestDtos.DecisionRequest;
import com.accessflow.request.AccessRequestDtos.RequestQuery;
import com.accessflow.request.AccessRequestDtos.Scope;
import com.accessflow.request.AccessRequestDtos.SubmitRequest;
import com.accessflow.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/access-requests")
@Tag(name = "Access requests", description = "Request, review, approve, reject and cancel access")
public class AccessRequestController {

    private final AccessRequestService service;
    private final Clock clock;

    public AccessRequestController(AccessRequestService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Submit an access request",
            description = "Rejected with 409 if the caller already holds equal or higher access, or already has a "
                    + "pending request for the resource; 422 if the duration violates the resource's policy.")
    public AccessRequestResponse submit(@Valid @RequestBody SubmitRequest request, AuthenticatedUser actor) {
        return service.submit(request, actor);
    }

    @GetMapping
    @Operation(summary = "Search access requests",
            description = "scope=MINE (default) returns the caller's requests; scope=REVIEW the requests the caller "
                    + "may review. Sortable by createdAt, decidedAt, status, permissionLevel.")
    public PageResponse<AccessRequestResponse> search(AuthenticatedUser actor,
                                                      @RequestParam(defaultValue = "MINE") Scope scope,
                                                      @RequestParam(required = false) AccessRequestStatus status,
                                                      @RequestParam(required = false) UUID resourceId,
                                                      @RequestParam(required = false) PermissionLevel permissionLevel,
                                                      @RequestParam(required = false) String search,
                                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "25") int size,
                                                      @RequestParam(required = false) String sort) {
        return service.search(new RequestQuery(scope, status, resourceId, permissionLevel, search, from, to),
                actor, page, size, sort);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an access request")
    public AccessRequestResponse get(@PathVariable UUID id, AuthenticatedUser actor) {
        return service.get(id, actor);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('APPROVER')")
    @Operation(summary = "Approve a pending request and create the grant",
            description = "Resource owner or administrator only; never the requester.")
    public AccessRequestResponse approve(@PathVariable UUID id, @Valid @RequestBody DecisionRequest decision,
                                         AuthenticatedUser actor) {
        return service.approve(id, decision, actor);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('APPROVER')")
    @Operation(summary = "Reject a pending request (comment required)")
    public AccessRequestResponse reject(@PathVariable UUID id, @Valid @RequestBody DecisionRequest decision,
                                        AuthenticatedUser actor) {
        return service.reject(id, decision, actor);
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel your own pending request")
    public AccessRequestResponse cancel(@PathVariable UUID id, @RequestParam(required = false) Long version,
                                        AuthenticatedUser actor) {
        return service.cancel(id, version, actor);
    }

    @GetMapping(value = "/export", produces = "text/csv")
    @Operation(summary = "Export requests in the given scope as CSV")
    public ResponseEntity<byte[]> export(AuthenticatedUser actor,
                                         @RequestParam(defaultValue = "MINE") Scope scope,
                                         @RequestParam(required = false) AccessRequestStatus status,
                                         @RequestParam(required = false) UUID resourceId,
                                         @RequestParam(required = false) PermissionLevel permissionLevel,
                                         @RequestParam(required = false) String search) {
        RequestQuery query = new RequestQuery(scope, status, resourceId, permissionLevel, search, null, null);
        return CsvResponses.attachment("accessflow-requests", service.exportCsv(query, actor), clock);
    }
}
