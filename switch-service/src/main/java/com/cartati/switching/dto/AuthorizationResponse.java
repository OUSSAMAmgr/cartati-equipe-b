package com.cartati.switching.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.PendingReason;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Décision renvoyée à l'acquéreur (contrat : AuthorizationResponse). {@code refusalCode} si et seulement si
 * REFUSEE ; {@code pendingReason} si EN_ATTENTE (OTP_REQUIRED ou ISSUER_TIMEOUT). PAN masqué.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuthorizationResponse(
        UUID transactionId,
        TransactionStatus status,
        RefusalCode refusalCode,
        PendingReason pendingReason,
        String authorizationCode,
        String issuerId,
        long amount,
        String maskedPan,
        Instant otpExpiresAt,
        Integer otpAttemptsLeft,
        Instant respondedAt
) {
}
