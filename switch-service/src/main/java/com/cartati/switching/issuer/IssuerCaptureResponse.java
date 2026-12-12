package com.cartati.switching.issuer;

import java.time.Instant;
import java.util.UUID;

import com.cartati.commons.transaction.TransactionStatus;

/** Réponse de {@code POST /api/issuer/captures} (contrat issuer.yaml : CaptureResponse). */
public record IssuerCaptureResponse(UUID transactionId, TransactionStatus status, Long capturedAmount,
                                    Instant capturedAt) {
}
