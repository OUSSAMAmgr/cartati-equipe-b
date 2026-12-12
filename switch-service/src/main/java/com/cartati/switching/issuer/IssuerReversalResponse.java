package com.cartati.switching.issuer;

import java.time.Instant;
import java.util.UUID;

import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.event.ReversalResult;

/** Réponse de {@code POST /api/issuer/reversals} (contrat issuer.yaml : ReversalResponse). */
public record IssuerReversalResponse(UUID transactionId, ReversalResult result, TransactionStatus status,
                                     Instant processedAt) {
}
