package com.cartati.token.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.cartati.token.config.TokenProperties;

class PanCipherTest {

    static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    static final String OTHER_KEY = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=";
    static final String PAN = "4532101234567897";

    static TokenProperties properties(String encryption, String hmac, String cryptogram) {
        return new TokenProperties(new TokenProperties.Crypto(encryption, hmac, cryptogram), java.time.Duration.ofSeconds(60),
                "990000", List.of("issuer-service"), List.of("switch-service"));
    }

    @Test
    void encrypt_then_decrypt_returns_the_pan() {
        PanCipher cipher = new PanCipher(properties(KEY, KEY, KEY));
        assertThat(cipher.decrypt(cipher.encrypt(PAN))).isEqualTo(PAN);
    }

    @Test
    void ciphertext_never_contains_the_pan_and_differs_each_time() {
        PanCipher cipher = new PanCipher(properties(KEY, KEY, KEY));
        byte[] first = cipher.encrypt(PAN);
        assertThat(new String(first, StandardCharsets.ISO_8859_1)).doesNotContain(PAN);
        assertThat(first).isNotEqualTo(cipher.encrypt(PAN));
    }

    @Test
    void altered_ciphertext_or_wrong_key_is_rejected() {
        PanCipher cipher = new PanCipher(properties(KEY, KEY, KEY));
        byte[] stored = cipher.encrypt(PAN);
        stored[stored.length - 1] ^= 1;
        assertThatThrownBy(() -> cipher.decrypt(stored)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PanCipher(properties(OTHER_KEY, KEY, KEY)).decrypt(cipher.encrypt(PAN)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(PAN);
    }

    @Test
    void missing_key_stops_the_startup() {
        assertThatThrownBy(() -> new PanCipher(properties("", KEY, KEY)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("PAN_ENCRYPTION_KEY");
        assertThatThrownBy(() -> new PanCipher(properties("c2hvcnQ=", KEY, KEY)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 octets");
    }

    @Test
    void pan_digest_is_deterministic_and_keyed() {
        PanDigest digest = new PanDigest(properties(KEY, KEY, KEY));
        assertThat(digest.of(PAN)).hasSize(64).isEqualTo(digest.of(PAN)).doesNotContain(PAN);
        assertThat(new PanDigest(properties(KEY, OTHER_KEY, KEY)).of(PAN)).isNotEqualTo(digest.of(PAN));
    }
}
