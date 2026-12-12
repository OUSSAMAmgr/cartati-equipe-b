package com.cartati.switching.fault;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class FaultModeTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");

    @Test
    void slow_bank_requires_a_delay_and_other_modes_refuse_one() {
        assertThatThrownBy(() -> FaultMode.create("BANK_C", FaultType.SLOW_BANK, null, NOW, null, "t"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FaultMode.create("BANK_C", FaultType.BANK_DOWN, 1000, NOW, null, "t"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(FaultMode.create("BANK_C", FaultType.SLOW_BANK, 1000, NOW, null, "t").getDelayMs()).isEqualTo(1000);
    }

    @Test
    void none_is_never_stored() {
        assertThatThrownBy(() -> FaultMode.create("BANK_C", FaultType.NONE, null, NOW, null, "t"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_fault_without_expiry_stays_active_and_an_expired_one_does_not() {
        FaultMode forever = FaultMode.create("BANK_C", FaultType.BANK_DOWN, null, NOW, null, "t");
        FaultMode brief = FaultMode.create("BANK_C", FaultType.BANK_DOWN, null, NOW, NOW.plusSeconds(10), "t");

        assertThat(forever.isActiveAt(NOW.plusSeconds(86_400))).isTrue();
        assertThat(brief.isActiveAt(NOW.plusSeconds(9))).isTrue();
        assertThat(brief.isActiveAt(NOW.plusSeconds(10))).isFalse();
    }

    @Test
    void replace_swaps_the_fault_of_the_issuer() {
        FaultMode fault = FaultMode.create("BANK_C", FaultType.SLOW_BANK, 500, NOW, null, "t");
        fault.replace(FaultType.LOST_RESPONSE, null, NOW.plusSeconds(1), null, "u");

        assertThat(fault.getMode()).isEqualTo(FaultType.LOST_RESPONSE);
        assertThat(fault.getDelayMs()).isNull();
        assertThat(fault.getActivatedBy()).isEqualTo("u");
    }
}
