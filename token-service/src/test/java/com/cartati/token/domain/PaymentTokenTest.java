package com.cartati.token.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class PaymentTokenTest {

    private static final Instant NOW = Instant.parse("2026-12-13T10:00:00Z");
    private static final UUID USER = UUID.randomUUID();

    static PaymentToken token() {
        return PaymentToken.create("9900001234567890", new PaymentToken.Card(UUID.randomUUID(), UUID.randomUUID(),
                USER, "pixel-8", new byte[] {1, 2, 3}, "hash", "453210******7897", 12, 2030), NOW);
    }

    @Test
    void a_new_token_is_active_and_owned_by_its_user() {
        PaymentToken token = token();
        assertThat(token.isActive()).isTrue();
        assertThat(token.isOwnedBy(USER)).isTrue();
        assertThat(token.isOwnedBy(UUID.randomUUID())).isFalse();
    }

    @Test
    void suspension_is_final_and_idempotent() {
        PaymentToken token = token();
        assertThat(token.suspend(NOW.plusSeconds(5))).isTrue();
        assertThat(token.suspend(NOW.plusSeconds(10))).isFalse();
        assertThat(token.getStatus()).isEqualTo(TokenStatus.SUSPENDED);
        assertThat(token.getSuspendedAt()).isEqualTo(NOW.plusSeconds(5));
    }

    @Test
    void to_string_shows_neither_pan_nor_token() {
        assertThat(token().toString()).doesNotContain("9900001234567890").contains("453210******7897");
    }
}
