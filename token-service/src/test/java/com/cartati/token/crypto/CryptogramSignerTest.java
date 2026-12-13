package com.cartati.token.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class CryptogramSignerTest {

    private static final Instant AT = Instant.parse("2026-12-13T10:00:00.123456Z");
    private final CryptogramSigner signer = new CryptogramSigner(
            PanCipherTest.properties(PanCipherTest.KEY, PanCipherTest.KEY, PanCipherTest.KEY));

    @Test
    void the_cryptogram_is_a_43_character_base64url_hmac() {
        assertThat(signer.sign("9900001234567890", 1250, "MAD", 1, AT)).matches("^[A-Za-z0-9_-]{43}$");
    }

    @Test
    void the_cryptogram_binds_token_amount_atc_and_timestamp() {
        String cryptogram = signer.sign("9900001234567890", 1250, "MAD", 3, AT);
        assertThat(signer.matches(cryptogram, "9900001234567890", 1250, "MAD", 3, AT)).isTrue();
        assertThat(signer.matches(cryptogram, "9900001234567891", 1250, "MAD", 3, AT)).isFalse();
        assertThat(signer.matches(cryptogram, "9900001234567890", 1251, "MAD", 3, AT)).isFalse();
        assertThat(signer.matches(cryptogram, "9900001234567890", 1250, "MAD", 4, AT)).isFalse();
        assertThat(signer.matches(cryptogram, "9900001234567890", 1250, "MAD", 3, AT.plusMillis(1))).isFalse();
        assertThat(signer.matches(null, "9900001234567890", 1250, "MAD", 3, AT)).isFalse();
    }

    @Test
    void another_key_gives_another_cryptogram() {
        CryptogramSigner other = new CryptogramSigner(
                PanCipherTest.properties(PanCipherTest.KEY, PanCipherTest.KEY, PanCipherTest.OTHER_KEY));
        assertThat(other.sign("9900001234567890", 1250, "MAD", 1, AT))
                .isNotEqualTo(signer.sign("9900001234567890", 1250, "MAD", 1, AT));
    }
}
