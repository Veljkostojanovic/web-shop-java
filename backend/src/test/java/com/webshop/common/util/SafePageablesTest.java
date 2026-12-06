package com.webshop.common.util;

import com.webshop.common.exceptions.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SafePageablesTest {

    private static final Set<String> ALLOWED = Set.of("id", "name", "createdAt");
    private static final Sort DEFAULT = Sort.by(Sort.Direction.DESC, "createdAt");

    private static List<String> orderOf(Pageable pageable) {
        return pageable.getSort().stream()
                .map(order -> order.getProperty() + "," + order.getDirection())
                .toList();
    }

    @Test
    void sortFieldOutsideTheAllowList_isRejected() {
        Pageable sneaky = PageRequest.of(0, 20, Sort.by("passwordHash"));

        assertThatThrownBy(() -> SafePageables.withSafeSort(sneaky, ALLOWED, DEFAULT))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Invalid sort field: passwordHash");
    }

    @Test
    void withoutSort_theDefaultIsUsed_plusIdAsTieBreaker() {
        Pageable safe = SafePageables.withSafeSort(PageRequest.of(0, 20), ALLOWED, DEFAULT);

        assertThat(orderOf(safe)).containsExactly("createdAt,DESC", "id,ASC");
    }

    @Test
    void requestedSort_isKept_andIdIsAppendedOnce() {
        Pageable requested = PageRequest.of(0, 20, Sort.by(Sort.Direction.ASC, "name"));

        assertThat(orderOf(SafePageables.withSafeSort(requested, ALLOWED, DEFAULT)))
                .containsExactly("name,ASC", "id,ASC");
    }

    @Test
    void sortThatAlreadyContainsId_isNotGivenASecondOne() {
        Pageable requested = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "id"));

        assertThat(orderOf(SafePageables.withSafeSort(requested, ALLOWED, DEFAULT)))
                .containsExactly("id,DESC");
    }

    @Test
    void pageNumberAndSize_arePreserved() {
        Pageable safe = SafePageables.withSafeSort(PageRequest.of(3, 15), ALLOWED, DEFAULT);

        assertThat(safe.getPageNumber()).isEqualTo(3);
        assertThat(safe.getPageSize()).isEqualTo(15);
    }
}
