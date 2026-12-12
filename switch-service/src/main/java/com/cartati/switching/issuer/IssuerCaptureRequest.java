package com.cartati.switching.issuer;

import java.util.UUID;

/** Corps de {@code POST /api/issuer/captures} (contrat issuer.yaml : CaptureRequest). Montant en centimes. */
public record IssuerCaptureRequest(UUID transactionId, long amount) {
}
