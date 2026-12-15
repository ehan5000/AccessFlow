package com.accessflow.common.api;

import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Map;

/**
 * Builds a {@link Pageable} from untrusted query parameters.
 *
 * <p>Sort fields are resolved through an explicit allow-list that maps public API names to
 * entity paths, so clients cannot sort on arbitrary (possibly sensitive or unindexed) columns
 * and the API contract does not leak the persistence model. Page size is capped.
 */
public final class PageQuery {

    public static final int MAX_PAGE_SIZE = 100;

    private PageQuery() {
    }

    public static Pageable of(int page, int size, String sort, Map<String, String> sortableFields, Sort defaultSort) {
        if (page < 0) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "page must be zero or greater");
        }
        int boundedSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        return PageRequest.of(page, boundedSize, parseSort(sort, sortableFields, defaultSort));
    }

    static Sort parseSort(String sort, Map<String, String> sortableFields, Sort defaultSort) {
        if (sort == null || sort.isBlank()) {
            return defaultSort;
        }
        String[] parts = sort.split(",");
        String field = parts[0].trim();
        String path = sortableFields.get(field);
        if (path == null) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "Unsupported sort field '" + field + "'. Allowed: " + String.join(", ", sortableFields.keySet()));
        }
        Sort.Direction direction = parts.length > 1 && parts[1].trim().equalsIgnoreCase("asc")
                ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(direction, path);
    }
}
