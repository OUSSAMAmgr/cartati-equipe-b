package com.cartati.switching.domain;

import java.time.Instant;
import java.util.Objects;

import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;

/**
 * Réponse explicite d'un émetteur (contrat : IssuerAuthorizationResponse), seule source d'une AUTORISEE.
 *
 * @param status            AUTORISEE, REFUSEE ou EN_ATTENTE (OTP)
 * @param refusalCode       présent si et seulement si REFUSEE
 * @param pendingReason     OTP_REQUIRED si EN_ATTENTE
 * @param authorizationCode présent si AUTORISEE
 */
public record IssuerDecision(
        TransactionStatus status,
        RefusalCode refusalCode,
        PendingReason pendingReason,
        String authorizationCode,
        Instant otpExpiresAt,
        Integer otpAttemptsLeft
) {

    public IssuerDecision {
        Objects.requireNonNull(status, "status");
        if ((status == TransactionStatus.REFUSEE) != (refusalCode != null)) {
            throw new IllegalArgumentException("refusalCode présent si et seulement si REFUSEE");
        }
        if (status == TransactionStatus.AUTORISEE && (authorizationCode == null || authorizationCode.isBlank())) {
            throw new IllegalArgumentException("AUTORISEE sans code d'autorisation");
        }
        if (status == TransactionStatus.EN_ATTENTE && pendingReason != PendingReason.OTP_REQUIRED) {
            throw new IllegalArgumentException("un émetteur ne met EN_ATTENTE que pour l'OTP");
        }
        if (status != TransactionStatus.AUTORISEE && status != TransactionStatus.REFUSEE
                && status != TransactionStatus.EN_ATTENTE) {
            throw new IllegalArgumentException("décision d'autorisation inattendue : " + status);
        }
    }

    public static IssuerDecision authorized(String authorizationCode) {
        return new IssuerDecision(TransactionStatus.AUTORISEE, null, null, authorizationCode, null, null);
    }

    public static IssuerDecision refused(RefusalCode code) {
        return new IssuerDecision(TransactionStatus.REFUSEE, code, null, null, null, null);
    }

    public static IssuerDecision otpRequired(Instant otpExpiresAt, Integer otpAttemptsLeft) {
        return new IssuerDecision(TransactionStatus.EN_ATTENTE, null, PendingReason.OTP_REQUIRED, null,
                otpExpiresAt, otpAttemptsLeft);
    }
}
