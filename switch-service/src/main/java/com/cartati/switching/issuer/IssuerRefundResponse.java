package com.cartati.switching.issuer;

import java.time.Instant;
import java.util.UUID;

import com.cartati.commons.transaction.TransactionStatus;

/** Réponse de {@code POST /api/issuer/refunds} (contrat issuer.yaml : RefundResponse). */
public record IssuerRefundResponse(UUID refundId, UUID transactionId, Long amount, Long refundedTotal,
                                   TransactionStatus status, String creditedAccount, Instant refundedAt) {
}
