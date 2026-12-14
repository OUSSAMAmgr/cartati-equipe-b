package com.cartati.switching.fraud;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Empreinte d'une carte pour les compteurs anti-fraude : HMAC-SHA256 du PAN avec une clé secrète. Un simple
 * SHA-256 se retrouverait par force brute (BIN connu, 9 chiffres libres, Luhn) ; sans la clé, l'empreinte ne
 * révèle rien. Le PAN n'est jamais écrit dans Redis ni dans les logs.
 */
public final class CardFingerprint {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public CardFingerprint(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalStateException("cartati.switch.fraud.card-hash-key (SWITCH_CARD_HASH_KEY) manquante");
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("SWITCH_CARD_HASH_KEY n'est pas du base64", e);
        }
        if (raw.length < 32) {
            throw new IllegalStateException("SWITCH_CARD_HASH_KEY doit faire au moins 32 octets");
        }
        this.key = new SecretKeySpec(raw, ALGORITHM);
    }

    /** 32 caractères hexadécimaux (128 bits : assez pour des clés de compteur, sans collision pratique). */
    public String of(String pan) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal(pan.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 indisponible", e);
        }
    }
}
