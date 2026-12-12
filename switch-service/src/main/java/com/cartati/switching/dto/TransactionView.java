package com.cartati.switching.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.Channel;
import com.cartati.switching.domain.PendingReason;
import com.cartati.switching.domain.ReversalStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Entrée du journal (contrat : TransactionView). Montants en centimes, PAN masqué. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TransactionView(
        UUID transactionId,
        TransactionStatus status,
        RefusalCode refusalCode,
        PendingReason pendingReason,
        String authorizationCode,
        String acquirerId,
        String issuerId,
        String merchantId,
        Channel channel,
        long amount,
        long capturedAmount,
        long refundedAmount,
        String currency,
        String maskedPan,
        ReversalStatus reversalStatus,
        Long issuerLatencyMs,
        Instant createdAt,
        Instant updatedAt
) {
}
