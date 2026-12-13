package com.cartati.switching.clearing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.Test;

class ClearingPeriodTest {

    private static final LocalTime CUTOFF = LocalTime.of(23, 0);
    private static final LocalDate D = LocalDate.parse("2026-12-12");

    @Test
    void a_business_day_runs_from_the_previous_cutoff_included_to_its_own_cutoff_excluded() {
        ClearingPeriod period = ClearingPeriod.of(D, CUTOFF);

        assertThat(period.start()).isEqualTo(Instant.parse("2026-12-11T23:00:00Z"));
        assertThat(period.end()).isEqualTo(Instant.parse("2026-12-12T23:00:00Z"));
    }

    @Test
    void an_operation_after_the_cutoff_belongs_to_the_next_business_day() {
        assertThat(ClearingPeriod.businessDateAt(Instant.parse("2026-12-12T00:00:00Z"), CUTOFF)).isEqualTo(D);
        assertThat(ClearingPeriod.businessDateAt(Instant.parse("2026-12-12T22:59:59.999999Z"), CUTOFF)).isEqualTo(D);
        assertThat(ClearingPeriod.businessDateAt(Instant.parse("2026-12-12T23:00:00Z"), CUTOFF))
                .isEqualTo(D.plusDays(1));
    }

    @Test
    void the_nightly_batch_takes_the_day_that_just_closed() {
        assertThat(ClearingPeriod.lastClosedAt(Instant.parse("2026-12-12T23:01:00Z"), CUTOFF)).isEqualTo(D);
        // Batch reporté après minuit : toujours la même journée
        assertThat(ClearingPeriod.lastClosedAt(Instant.parse("2026-12-13T00:30:00Z"), CUTOFF)).isEqualTo(D);
    }

    @Test
    void a_day_still_running_is_covered_up_to_now_and_a_closed_day_entirely() {
        Instant now = Instant.parse("2026-12-12T15:00:00Z");

        ClearingPeriod running = ClearingPeriod.elapsed(D, CUTOFF, now);
        assertThat(running.start()).isEqualTo(Instant.parse("2026-12-11T23:00:00Z"));
        assertThat(running.end()).isEqualTo(now);

        assertThat(ClearingPeriod.elapsed(D.minusDays(1), CUTOFF, now)).isEqualTo(ClearingPeriod.of(D.minusDays(1), CUTOFF));
    }

    @Test
    void a_day_not_yet_started_is_refused() {
        Instant now = Instant.parse("2026-12-12T15:00:00Z");

        assertThatThrownBy(() -> ClearingPeriod.elapsed(D.plusDays(1), CUTOFF, now))
                .isInstanceOf(InvalidClearingDateException.class);
        assertThatThrownBy(() -> ClearingPeriod.elapsed(D, CUTOFF, Instant.parse("2026-12-11T23:00:00Z")))
                .isInstanceOf(InvalidClearingDateException.class);
    }
}
