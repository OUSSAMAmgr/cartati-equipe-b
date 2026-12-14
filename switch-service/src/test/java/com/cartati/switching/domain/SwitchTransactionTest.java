package com.cartati.switching.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.cartati.commons.transaction.IllegalTransitionException;
import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;

class SwitchTransactionTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");

    private static SwitchTransaction pending() {
        return SwitchTransaction.create(new SwitchTransaction.Request(UUID.randomUUID(), "BANK_A", "M1", null, "MA",
                Channel.POS, 1250, "MAD", "453210******0010", NOW), "BANK_C", "hash", NOW);
    }

    @Test
    void a_new_entry_is_pending_without_reversal() {
        SwitchTransaction tx = pending();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(tx.getReversalStatus()).isEqualTo(ReversalStatus.NONE);
        assertThat(tx.getPendingReason()).isNull();
        assertThat(tx.getRespondedAt()).isNull();
    }

    @Test
    void an_authorized_entry_is_captured_for_at_most_its_amount_then_cannot_be_cancelled() {
        SwitchTransaction tx = pending();
        tx.applyDecision(IssuerDecision.authorized("A1B2C3"), 42, NOW);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.capture(tx.getAmount() + 1, NOW))
                .isInstanceOf(IllegalArgumentException.class);

        tx.capture(tx.getAmount() - 1, NOW.plusSeconds(60));

        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.CAPTUREE);
        assertThat(tx.getCapturedAmount()).isEqualTo(tx.getAmount() - 1);
        assertThat(tx.isCaptured()).isTrue();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.cancel(NOW))
                .isInstanceOf(com.cartati.commons.transaction.IllegalTransitionException.class);
    }

    @Test
    void a_capture_keeps_the_issuer_date_or_the_switch_date_when_the_issuer_gives_none() {
        SwitchTransaction byIssuer = pending();
        byIssuer.applyDecision(IssuerDecision.authorized("A1B2C3"), 42, NOW);
        byIssuer.capture(1250, Instant.parse("2026-12-12T22:59:59.999999Z"), NOW.plusSeconds(3600 * 13));
        assertThat(byIssuer.getCapturedAt()).isEqualTo(Instant.parse("2026-12-12T22:59:59.999999Z"));

        SwitchTransaction undated = pending();
        undated.applyDecision(IssuerDecision.authorized("A1B2C3"), 42, NOW);
        undated.capture(1250, null, NOW.plusSeconds(5));
        assertThat(undated.getCapturedAt()).isEqualTo(NOW.plusSeconds(5));
    }

    @Test
    void the_refunded_total_of_the_issuer_never_goes_down_and_full_refund_is_final() {
        SwitchTransaction tx = pending();
        tx.applyDecision(IssuerDecision.authorized("A1B2C3"), 42, NOW);
        tx.capture(tx.getAmount(), NOW);

        assertThat(tx.applyRefund(300, TransactionStatus.CAPTUREE, NOW)).isTrue();
        assertThat(tx.applyRefund(100, TransactionStatus.CAPTUREE, NOW)).isFalse();
        assertThat(tx.getRefundedAmount()).isEqualTo(300);
        assertThat(tx.applyRefund(tx.getAmount(), TransactionStatus.REMBOURSEE, NOW)).isTrue();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.REMBOURSEE);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> tx.applyRefund(tx.getAmount() + 1, TransactionStatus.REMBOURSEE, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void only_an_authorized_entry_can_be_cancelled_by_the_merchant() {
        SwitchTransaction authorized = pending();
        authorized.applyDecision(IssuerDecision.authorized("A1B2C3"), 42, NOW);
        authorized.cancel(NOW);
        assertThat(authorized.getStatus()).isEqualTo(TransactionStatus.ANNULEE);

        SwitchTransaction refused = pending();
        refused.refuseWithoutIssuer(com.cartati.commons.transaction.RefusalCode.BANQUE_INDISPONIBLE, 0L, NOW);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> refused.cancel(NOW))
                .isInstanceOf(com.cartati.commons.transaction.IllegalTransitionException.class);
    }

    @Test
    void an_explicit_authorization_from_the_issuer_authorizes() {
        SwitchTransaction tx = pending();
        tx.applyDecision(IssuerDecision.authorized("A1B2C3"), 42, NOW);
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.AUTORISEE);
        assertThat(tx.getAuthorizationCode()).isEqualTo("A1B2C3");
        assertThat(tx.getIssuerLatencyMs()).isEqualTo(42);
    }

    @Test
    void an_otp_request_keeps_the_entry_pending_with_otp_required() {
        SwitchTransaction tx = pending();
        tx.applyDecision(IssuerDecision.otpRequired(NOW.plusSeconds(300), 3), 10, NOW);
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(tx.isAwaitingOtp()).isTrue();
        assertThat(tx.getOtpAttemptsLeft()).isEqualTo(3);
    }

    @Test
    void a_timeout_stays_pending_and_requires_a_reversal_never_authorized() {
        SwitchTransaction tx = pending();
        tx.markIssuerTimeout(5000, NOW);
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(tx.getPendingReason()).isEqualTo(PendingReason.ISSUER_TIMEOUT);
        assertThat(tx.getReversalStatus()).isEqualTo(ReversalStatus.PENDING);
    }

    @Test
    void an_unavailable_issuer_refuses_with_banque_indisponible() {
        SwitchTransaction tx = pending();
        tx.refuseWithoutIssuer(RefusalCode.BANQUE_INDISPONIBLE, 0L, NOW);
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(tx.getRefusalCode()).isEqualTo(RefusalCode.BANQUE_INDISPONIBLE);
    }

    @Test
    void a_final_entry_cannot_receive_another_decision() {
        SwitchTransaction tx = pending();
        tx.applyDecision(IssuerDecision.refused(RefusalCode.SOLDE_INSUFFISANT), 10, NOW);
        assertThatThrownBy(() -> tx.applyDecision(IssuerDecision.authorized("A1B2C3"), 10, NOW))
                .isInstanceOf(IllegalTransitionException.class);
        assertThatThrownBy(() -> tx.markIssuerTimeout(10, NOW)).isInstanceOf(IllegalTransitionException.class);
        assertThatThrownBy(() -> tx.applyDecision(IssuerDecision.otpRequired(NOW, 3), 10, NOW))
                .isInstanceOf(IllegalTransitionException.class);
    }

    @Test
    void a_same_request_is_recognised_by_its_fingerprint() {
        SwitchTransaction tx = pending();
        assertThat(tx.isSameRequest("hash")).isTrue();
        assertThat(tx.isSameRequest("other")).isFalse();
    }

    @Test
    void an_issuer_decision_must_be_consistent() {
        assertThatThrownBy(() -> new IssuerDecision(TransactionStatus.REFUSEE, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IssuerDecision(TransactionStatus.AUTORISEE, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IssuerDecision(TransactionStatus.EN_ATTENTE, null, PendingReason.ISSUER_TIMEOUT,
                null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IssuerDecision(TransactionStatus.CAPTUREE, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
