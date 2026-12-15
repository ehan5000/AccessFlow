package com.accessflow.request;

import com.accessflow.common.api.PageQuery;
import com.accessflow.common.api.PageResponse;
import com.accessflow.grant.AccessGrant;
import com.accessflow.grant.GrantService;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.ResourceDtos.ResourceResponse;
import com.accessflow.resource.ResourceService;
import com.accessflow.security.AuthenticatedUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read model for the resource catalog: each resource annotated with the caller's current grant
 * and pending request. Three queries per page regardless of page size (no N+1).
 */
@Service
public class CatalogService {

    private static final Map<String, String> SORTABLE = Map.of(
            "name", "name", "type", "type", "sensitivity", "sensitivity", "createdAt", "createdAt");

    private final ResourceService resources;
    private final GrantService grants;
    private final AccessRequestRepository requests;

    public CatalogService(ResourceService resources, GrantService grants, AccessRequestRepository requests) {
        this.resources = resources;
        this.grants = grants;
        this.requests = requests;
    }

    public record MyGrant(UUID id, PermissionLevel permissionLevel, Instant expiresAt) {
    }

    public record MyPendingRequest(UUID id, PermissionLevel permissionLevel, Instant createdAt) {
    }

    public record CatalogItem(ResourceResponse resource, MyGrant myGrant, MyPendingRequest myPendingRequest) {
    }

    @Transactional(readOnly = true)
    public PageResponse<CatalogItem> browse(ResourceService.SearchCriteria criteria, AuthenticatedUser actor,
                                            int page, int size, String sort) {
        Page<ProtectedResource> resultPage = resources.searchEntities(criteria,
                PageQuery.of(page, size, sort, SORTABLE, Sort.by("name")));
        List<UUID> ids = resultPage.getContent().stream().map(ProtectedResource::getId).toList();

        Map<UUID, AccessGrant> myGrants = grants.activeGrantsFor(actor.id(), ids).stream()
                .collect(Collectors.toMap(g -> g.getResource().getId(), Function.identity()));
        Map<UUID, AccessRequest> myPending = ids.isEmpty() ? Map.of()
                : requests.findPendingForUserAndResources(actor.id(), ids).stream()
                .collect(Collectors.toMap(r -> r.getResource().getId(), Function.identity()));

        return PageResponse.of(resultPage, resource -> {
            AccessGrant grant = myGrants.get(resource.getId());
            AccessRequest pending = myPending.get(resource.getId());
            return new CatalogItem(ResourceResponse.from(resource),
                    grant == null ? null : new MyGrant(grant.getId(), grant.getPermissionLevel(), grant.getExpiresAt()),
                    pending == null ? null : new MyPendingRequest(pending.getId(), pending.getPermissionLevel(), pending.getCreatedAt()));
        });
    }
}
