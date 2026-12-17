package com.wagba.orders.order;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;

class PagingTest {

    @Test
    void sortsNewestFirst_withTheIdAsTieBreaker() {
        Pageable p = Paging.newestFirst(0, 20, 50);

        assertThat(p.getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(p.getSort().getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(p.getSort().stream().map(Sort.Order::getProperty)).containsExactly("createdAt", "id");
    }

    @Test
    void aNegativePage_becomesTheFirstPage() {
        assertThat(Paging.newestFirst(-3, 20, 50).getPageNumber()).isZero();
        assertThat(Paging.newestFirst(7, 20, 50).getPageNumber()).isEqualTo(7);
    }

    @Test
    void theSize_isKeptBetweenOneAndTheLimit() {
        assertThat(Paging.newestFirst(0, 1000, 50).getPageSize()).isEqualTo(50);
        assertThat(Paging.newestFirst(0, 0, 50).getPageSize()).isEqualTo(1);
        assertThat(Paging.newestFirst(0, -5, 50).getPageSize()).isEqualTo(1);
        assertThat(Paging.newestFirst(0, 35, 100).getPageSize()).isEqualTo(35);
    }
}