package com.cartati.switching.clearing;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Ligne {@code D} d'un fichier de compensation : une capture ou un remboursement, horodaté par l'émetteur.
 * PAN masqué uniquement.
 */
public record ClearingLine(
        int lineNo,
        ClearingLineType lineType,
        UUID transactionId,
        UUID refundId,
        String acquirerId,
        String merchantId,
        String maskedPan,
        long amount,
        String currency,
        Instant occurredAt,
        String authorizationCode
) {

    public ClearingLine {
        Objects.requireNonNull(lineType, "lineType");
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (amount <= 0) {
            throw new IllegalArgumentException("montant en centimes strictement positif : " + amount);
        }
        if ((lineType == ClearingLineType.REFUND) != (refundId != null)) {
            throw new IllegalArgumentException("refundId présent si et seulement si la ligne est un REFUND");
        }
    }
}
