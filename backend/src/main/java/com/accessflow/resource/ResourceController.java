package com.accessflow.resource;

import com.accessflow.common.api.PageResponse;
import com.accessflow.resource.ResourceDtos.ResourceRequest;
import com.accessflow.resource.ResourceDtos.ResourceResponse;
import com.accessflow.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/resources")
@Tag(name = "Resources", description = "Protected resources: applications, databases, repositories, environments and services")
public class ResourceController {

    private final ResourceService resourceService;

    public ResourceController(ResourceService resourceService) {
        this.resourceService = resourceService;
    }

    @GetMapping
    @Operation(summary = "Search resources", description = "Sortable by name, type, sensitivity, createdAt, updatedAt.")
    public PageResponse<ResourceResponse> search(@RequestParam(required = false) String search,
                                                 @RequestParam(required = false) ResourceType type,
                                                 @RequestParam(required = false) Sensitivity sensitivity,
                                                 @RequestParam(required = false) UUID ownerId,
                                                 @RequestParam(defaultValue = "false") boolean includeArchived,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "25") int size,
                                                 @RequestParam(required = false) String sort) {
        return resourceService.search(new ResourceService.SearchCriteria(search, type, sensitivity, ownerId, includeArchived),
                page, size, sort);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a resource")
    public ResourceResponse get(@PathVariable UUID id) {
        return resourceService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Register a protected resource (administrators)")
    public ResourceResponse create(@Valid @RequestBody ResourceRequest request, AuthenticatedUser actor) {
        return resourceService.create(request, actor);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update a resource (administrators)")
    public ResourceResponse update(@PathVariable UUID id, @Valid @RequestBody ResourceRequest request,
                                   AuthenticatedUser actor) {
        return resourceService.update(id, request, actor);
    }

    @PostMapping("/{id}/archive")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Archive a resource (administrators)",
            description = "Atomically revokes all active grants and cancels all pending requests for the resource.")
    public ResourceResponse archive(@PathVariable UUID id, @RequestParam(required = false) Long version,
                                    AuthenticatedUser actor) {
        return resourceService.archive(id, version, actor);
    }
}
