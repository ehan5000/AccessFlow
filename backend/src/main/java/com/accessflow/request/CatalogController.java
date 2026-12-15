package com.accessflow.request;

import com.accessflow.common.api.PageResponse;
import com.accessflow.resource.ResourceService;
import com.accessflow.resource.ResourceType;
import com.accessflow.resource.Sensitivity;
import com.accessflow.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog")
@Tag(name = "Catalog", description = "Browse requestable resources with the caller's current access")
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping
    @Operation(summary = "Browse active resources, annotated with the caller's grant and pending request")
    public PageResponse<CatalogService.CatalogItem> browse(AuthenticatedUser actor,
                                                           @RequestParam(required = false) String search,
                                                           @RequestParam(required = false) ResourceType type,
                                                           @RequestParam(required = false) Sensitivity sensitivity,
                                                           @RequestParam(defaultValue = "0") int page,
                                                           @RequestParam(defaultValue = "24") int size,
                                                           @RequestParam(required = false) String sort) {
        return catalogService.browse(new ResourceService.SearchCriteria(search, type, sensitivity, null, false),
                actor, page, size, sort);
    }
}
