package com.cartati.switching.issuer;

import java.time.Instant;
import java.util.UUID;

import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.IssuerDecision;
import com.cartati.switching.domain.PendingReason;

/** Décision de l'émetteur (contrat issuer.yaml : IssuerAuthorizationResponse), aussi réponse de /otp/verify. */
public record IssuerAuthorizationResponse(
        UUID transactionId,
        TransactionStatus status,
        RefusalCode refusalCode,
        PendingReason pendingReason,
        String authorizationCode,
        Long amount,
        String maskedPan,
        Instant otpExpiresAt,
        Integer otpAttemptsLeft,
        Instant respondedAt
) {

    /**
     * Décision métier ; une réponse incohérente (statut inattendu, AUTORISEE sans code...) lève
     * IllegalArgumentException : elle est traitée comme une réponse illisible, donc ambiguë (jamais AUTORISEE).
     * EN_ATTENTE ne peut venir que de l'OTP (OTP demandé, ou OTP faux avec des essais restants).
     */
    public IssuerDecision toDecision() {
        if (status == TransactionStatus.EN_ATTENTE) {
            return IssuerDecision.otpRequired(otpExpiresAt, otpAttemptsLeft);
        }
        return new IssuerDecision(status, refusalCode, null, authorizationCode, null, null);
    }
}
