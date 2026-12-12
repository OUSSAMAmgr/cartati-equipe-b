package com.cartati.switching.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import com.cartati.switching.dto.AuthorizationRequest;

/**
 * Empreinte SHA-256 d'une demande d'autorisation : même transactionId + même empreinte = doublon (réponse
 * rejouée) ; même transactionId + autre empreinte = 409 IDEMPOTENCY_CONFLICT. Calculée sur le PAN MASQUÉ :
 * un SHA-256 du PAN complet se retrouverait par force brute (BIN + 4 derniers chiffres + Luhn connus).
 */
final class RequestFingerprint {

    private RequestFingerprint() {
    }

    static String of(AuthorizationRequest request, String maskedPan) {
        String canonical = String.join("|",
                maskedPan,
                String.valueOf(request.card().expiryMonth()),
                String.valueOf(request.card().expiryYear()),
                String.valueOf(request.amount()),
                request.currencyOrDefault(),
                request.channel().name(),
                request.merchantId(),
                String.valueOf(request.acquirerId()));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }
}
