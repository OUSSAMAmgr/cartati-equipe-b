package com.cartati.token.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.cartati.token.config.TokenProperties;

/**
 * Empreinte HMAC-SHA256 du PAN ({@code PAN_HMAC_KEY}) : déterministe, donc indexable (retrouver les tokens d'une
 * carte sans déchiffrer le vault), mais impossible à inverser sans la clé (un SHA-256 simple le serait : un BIN
 * connu ne laisse que ~10^9 PAN possibles).
 */
@Component
public class PanDigest {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public PanDigest(TokenProperties properties) {
        this.key = new SecretKeySpec(CryptoKeys.decode(CryptoKeys.of(properties).panHmacKey(), "PAN_HMAC_KEY"), ALGORITHM);
    }

    /** 64 caractères hexadécimaux. */
    public String of(String pan) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(("PAN|" + pan).getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC indisponible", e);
        }
    }
}
