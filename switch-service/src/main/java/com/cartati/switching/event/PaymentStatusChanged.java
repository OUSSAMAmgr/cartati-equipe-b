package com.cartati.switching.event;

import java.time.Instant;
import java.util.UUID;

import com.cartati.commons.kafka.CartatiEvent;
import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.PendingReason;
import com.cartati.switching.domain.ReversalStatus;
import com.cartati.switching.domain.SwitchTransaction;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Message du topic {@code payment.status} (contrat events.yaml). Publié par le switch ({@code source: SWITCH})
 * à chaque changement de son journal, pour l'acquéreur ; lu par le switch quand il vient de l'émetteur
 * ({@code source: ISSUER}, accusé d'un reversal). Champs absents omis (le contrat refuse les {@code null}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentStatusChanged(
        UUID eventId,
        String eventType,
        UUID transactionId,
        EventSource source,
        TransactionStatus status,
        RefusalCode refusalCode,
        PendingReason pendingReason,
        String authorizationCode,
        ReversalResult reversalResult,
        ReversalStatus reversalStatus,
        String issuerId,
        Long amount,
        String currency,
        Instant occurredAt
) implements CartatiEvent {

    public static final String TYPE = "PaymentStatusChanged";

    /** État courant d'une entrée du journal, tel que l'acquéreur doit le connaître. */
    public static PaymentStatusChanged of(SwitchTransaction tx) {
        return new PaymentStatusChanged(UUID.randomUUID(), TYPE, tx.getTransactionId(), EventSource.SWITCH,
                tx.getStatus(), tx.getRefusalCode(), tx.getPendingReason(), tx.getAuthorizationCode(), null,
                tx.getReversalStatus(), tx.getIssuerId(), tx.getAmount(), tx.getCurrency(), tx.getUpdatedAt());
    }
}
