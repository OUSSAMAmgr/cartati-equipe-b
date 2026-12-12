package com.cartati.switching.issuer;

import java.util.UUID;

/** Corps de {@code POST /api/issuer/refunds} (contrat issuer.yaml : RefundRequest). Montant en centimes. */
public record IssuerRefundRequest(UUID refundId, UUID transactionId, long amount) {
}
