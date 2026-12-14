package com.cartati.switching.fraud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

class CardFingerprintTest {

    private static final String KEY_A = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String KEY_B = Base64.getEncoder().encodeToString("une-autre-cle-de-32-octets-!!!!!".getBytes());
    private static final String PAN = "4532100000000010";

    @Test
    void the_same_card_always_gives_the_same_fingerprint_without_revealing_the_pan() {
        CardFingerprint fingerprint = new CardFingerprint(KEY_A);

        assertThat(fingerprint.of(PAN)).isEqualTo(fingerprint.of(PAN)).hasSize(32).doesNotContain(PAN)
                .doesNotContain("0010").matches("[0-9a-f]{32}");
        assertThat(fingerprint.of("4532100000000028")).isNotEqualTo(fingerprint.of(PAN));
    }

    @Test
    void another_key_gives_another_fingerprint() {
        assertThat(new CardFingerprint(KEY_B).of(PAN)).isNotEqualTo(new CardFingerprint(KEY_A).of(PAN));
    }

    @Test
    void a_missing_or_short_key_stops_the_service() {
        assertThatThrownBy(() -> new CardFingerprint(null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CardFingerprint("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CardFingerprint("pas du base64 !")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CardFingerprint(Base64.getEncoder().encodeToString(new byte[16])))
                .isInstanceOf(IllegalStateException.class);
    }
}
