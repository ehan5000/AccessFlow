package com.accessflow.common;

import com.accessflow.common.api.PageQuery;
import com.accessflow.common.domain.Ids;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommonUtilitiesTest {

    private static final Map<String, String> SORTABLE = Map.of("name", "name", "owner", "owner.fullName");

    @Test
    void sortFieldsAreMappedThroughTheAllowList() {
        Pageable pageable = PageQuery.of(0, 20, "owner,asc", SORTABLE, Sort.by("name"));

        assertThat(pageable.getSort().getOrderFor("owner.fullName")).isNotNull()
                .extracting(Sort.Order::getDirection).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    void sortDefaultsToDescendingAndFallsBackToTheDefaultSort() {
        assertThat(PageQuery.of(0, 20, "name", SORTABLE, Sort.unsorted()).getSort().getOrderFor("name").getDirection())
                .isEqualTo(Sort.Direction.DESC);
        assertThat(PageQuery.of(0, 20, null, SORTABLE, Sort.by("name")).getSort()).isEqualTo(Sort.by("name"));
    }

    @Test
    void unknownSortFieldIsRejectedRatherThanPassedToTheDatabase() {
        assertThatThrownBy(() -> PageQuery.of(0, 20, "passwordHash", SORTABLE, Sort.unsorted()))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.BAD_REQUEST))
                .hasMessageContaining("passwordHash");
    }

    @Test
    void pageSizeIsClampedAndNegativePagesRejected() {
        assertThat(PageQuery.of(0, 10_000, null, SORTABLE, Sort.unsorted()).getPageSize()).isEqualTo(PageQuery.MAX_PAGE_SIZE);
        assertThat(PageQuery.of(0, 0, null, SORTABLE, Sort.unsorted()).getPageSize()).isEqualTo(1);
        assertThatThrownBy(() -> PageQuery.of(-1, 10, null, SORTABLE, Sort.unsorted())).isInstanceOf(ApiException.class);
    }

    @Test
    void idsAreVersion7UuidsThatSortByCreationTime() throws InterruptedException {
        UUID first = Ids.newId();
        Thread.sleep(2);
        UUID second = Ids.newId();

        assertThat(first.version()).isEqualTo(7);
        assertThat(first.variant()).isEqualTo(2);
        assertThat(first.toString().compareTo(second.toString())).isNegative();
    }

    @Test
    void idsAreUnique() {
        Set<UUID> ids = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            ids.add(Ids.newId());
        }
        assertThat(ids).hasSize(10_000);
    }
}
