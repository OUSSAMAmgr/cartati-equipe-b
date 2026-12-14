package com.cartati.switching.issuer;

import java.time.Instant;
import java.util.UUID;

/** Corps de {@code POST /api/issuer/reversals} (contrat issuer.yaml : ReversalRequest), voie HTTP synchrone. */
public record IssuerReversalRequest(UUID transactionId, String reason, long amount, Instant requestedAt) {

    /** Annulation demandée par le commerçant (motif du contrat). */
    public static IssuerReversalRequest merchantCancel(UUID transactionId, long amount, Instant now) {
        return new IssuerReversalRequest(transactionId, "MERCHANT_CANCEL", amount, now);
    }
}
