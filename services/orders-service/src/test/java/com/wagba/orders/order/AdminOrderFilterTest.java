package com.wagba.orders.order;

import com.wagba.orders.common.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminOrderFilterTest {

    private static AdminOrderFilter days(LocalDate from, LocalDate to) {
        return new AdminOrderFilter(null, null, null, null, from, to);
    }

    @Test
    void bothDaysAreIncluded_inUtc() {
        AdminOrderFilter f = days(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12));

        assertThat(f.fromInstant()).isEqualTo(Instant.parse("2026-12-10T00:00:00Z"));
        assertThat(f.toExclusive()).isEqualTo(Instant.parse("2026-12-13T00:00:00Z")); // the end of the 12th
    }

    @Test
    void anOpenEnd_meansNoLimit() {
        assertThat(days(null, null).fromInstant()).isNull();
        assertThat(days(null, null).toExclusive()).isNull();
        assertThat(days(LocalDate.of(2026, 12, 10), null).toExclusive()).isNull();
        assertThat(days(null, LocalDate.of(2026, 12, 10)).fromInstant()).isNull();
    }

    @Test
    void aSingleDay_isAValidRange_butAnInvertedRangeIsNot() {
        LocalDate day = LocalDate.of(2026, 12, 10);

        assertThat(days(day, day).toExclusive()).isEqualTo(Instant.parse("2026-12-11T00:00:00Z"));
        assertThatThrownBy(() -> days(day.plusDays(1), day))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("from");
    }
}