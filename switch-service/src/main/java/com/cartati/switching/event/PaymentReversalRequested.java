package com.cartati.switching.event;

import java.time.Instant;
import java.util.UUID;

import com.cartati.commons.kafka.CartatiEvent;
import com.cartati.switching.domain.SwitchTransaction;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Message du topic {@code payment.reversal} (contrat events.yaml) : le switch n'a pas eu de réponse de l'émetteur
 * à temps, l'émetteur doit annuler une éventuelle provision (ou poser une pierre tombale). Jamais de second débit.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentReversalRequested(
        UUID eventId,
        String eventType,
        UUID transactionId,
        String issuerId,
        String acquirerId,
        String merchantId,
        String reason,
        long amount,
        String currency,
        int attempt,
        Instant requestedAt,
        Instant occurredAt
) implements CartatiEvent {

    public static final String TYPE = "PaymentReversalRequested";
    /** Seul motif du switch : pas de réponse de l'émetteur dans le budget (5 s) ou réponse ambiguë. */
    public static final String ISSUER_TIMEOUT = "ISSUER_TIMEOUT";

    public static PaymentReversalRequested of(SwitchTransaction tx) {
        return new PaymentReversalRequested(UUID.randomUUID(), TYPE, tx.getTransactionId(), tx.getIssuerId(),
                tx.getAcquirerId(), tx.getMerchantId(), ISSUER_TIMEOUT, tx.getAmount(), tx.getCurrency(),
                tx.getReversalAttempts(), tx.getRequestedAt(), tx.getReversalRequestedAt());
    }
}
