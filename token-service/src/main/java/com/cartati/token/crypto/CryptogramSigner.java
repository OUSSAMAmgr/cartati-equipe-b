package com.cartati.token.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.cartati.token.config.TokenProperties;

/**
 * Cryptogramme = HMAC-SHA256(token, montant, devise, ATC, horodatage) avec la clé secrète du vault
 * ({@code CRYPTOGRAM_KEY}), en base64url (43 caractères). Sans la clé, impossible de fabriquer un cryptogramme
 * pour un autre montant ou un autre ATC ; changer un seul de ces champs dans le QR rend le cryptogramme faux.
 */
@Component
public class CryptogramSigner {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public CryptogramSigner(TokenProperties properties) {
        this.key = new SecretKeySpec(CryptoKeys.decode(CryptoKeys.of(properties).cryptogramKey(), "CRYPTOGRAM_KEY"),
                ALGORITHM);
    }

    public String sign(String token, long amount, String currency, long atc, Instant issuedAt) {
        String data = String.join("|", "CRYPTOGRAM", token, Long.toString(amount), currency, Long.toString(atc),
                Long.toString(issuedAt.toEpochMilli()));
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(data.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC indisponible", e);
        }
    }

    /** Comparaison à temps constant (la durée ne révèle pas combien de caractères sont justes). */
    public boolean matches(String presented, String token, long amount, String currency, long atc, Instant issuedAt) {
        if (presented == null) {
            return false;
        }
        return MessageDigest.isEqual(sign(token, amount, currency, atc, issuedAt).getBytes(StandardCharsets.US_ASCII),
                presented.getBytes(StandardCharsets.US_ASCII));
    }
}
