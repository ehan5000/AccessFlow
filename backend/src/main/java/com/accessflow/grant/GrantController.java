package com.accessflow.grant;

import com.accessflow.common.api.PageResponse;
import com.accessflow.common.csv.CsvResponses;
import com.accessflow.grant.GrantDtos.GrantQuery;
import com.accessflow.grant.GrantDtos.GrantResponse;
import com.accessflow.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/grants")
@Tag(name = "Grants", description = "Effective permissions: who has which access to what, and until when")
public class GrantController {

    private final GrantService grantService;
    private final Clock clock;

    public GrantController(GrantService grantService, Clock clock) {
        this.grantService = grantService;
        this.clock = clock;
    }

    @GetMapping
    @Operation(summary = "Search grants",
            description = "Scoped by role: employees see their own grants, approvers the grants on resources they own, "
                    + "administrators everything. mine=true restricts to the caller. Sortable by grantedAt, expiresAt, "
                    + "status, permissionLevel.")
    public PageResponse<GrantResponse> search(AuthenticatedUser actor,
                                              @RequestParam(defaultValue = "false") boolean mine,
                                              @RequestParam(required = false) GrantStatus status,
                                              @RequestParam(required = false) UUID resourceId,
                                              @RequestParam(required = false) UUID userId,
                                              @RequestParam(required = false) PermissionLevel permissionLevel,
                                              @RequestParam(required = false) @Min(0) @Max(365) Integer expiringWithinDays,
                                              @RequestParam(required = false) String search,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "25") int size,
                                              @RequestParam(required = false) String sort) {
        GrantQuery query = new GrantQuery(mine, status, resourceId, userId, permissionLevel, expiringWithinDays, search);
        return grantService.search(query, actor, page, size, sort);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a grant")
    public GrantResponse get(@PathVariable UUID id, AuthenticatedUser actor) {
        return grantService.get(id, actor);
    }

    @PostMapping("/{id}/revoke")
    @PreAuthorize("hasRole('APPROVER')")
    @Operation(summary = "Revoke a grant (resource owner or administrator)")
    public GrantResponse revoke(@PathVariable UUID id, @Valid @RequestBody GrantDtos.RevokeRequest request,
                                AuthenticatedUser actor) {
        return grantService.revoke(id, request, actor);
    }

    @GetMapping(value = "/export", produces = "text/csv")
    @Operation(summary = "Export grants visible to the caller as CSV")
    public ResponseEntity<byte[]> export(AuthenticatedUser actor,
                                         @RequestParam(defaultValue = "false") boolean mine,
                                         @RequestParam(required = false) GrantStatus status,
                                         @RequestParam(required = false) UUID resourceId,
                                         @RequestParam(required = false) PermissionLevel permissionLevel,
                                         @RequestParam(required = false) @Min(0) @Max(365) Integer expiringWithinDays,
                                         @RequestParam(required = false) String search) {
        GrantQuery query = new GrantQuery(mine, status, resourceId, null, permissionLevel, expiringWithinDays, search);
        return CsvResponses.attachment("accessflow-grants", grantService.exportCsv(query, actor), clock);
    }
}
