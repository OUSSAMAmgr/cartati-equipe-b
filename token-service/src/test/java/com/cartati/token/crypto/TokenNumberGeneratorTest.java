package com.cartati.token.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.cartati.commons.card.Luhn;

class TokenNumberGeneratorTest {

    private final TokenNumberGenerator generator =
            new TokenNumberGenerator(PanCipherTest.properties("k", "k", "k"));

    @Test
    void tokens_have_16_digits_the_reserved_prefix_and_a_valid_luhn_key() {
        for (int i = 0; i < 200; i++) {
            String token = generator.next();
            assertThat(token).matches("^990000[0-9]{10}$");
            assertThat(Luhn.isValid(token)).isTrue();
        }
    }

    @Test
    void tokens_are_random() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            seen.add(generator.next());
        }
        assertThat(seen).hasSizeGreaterThan(995);
    }
}
