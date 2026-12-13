package com.cartati.token.crypto;

import java.security.SecureRandom;

import org.springframework.stereotype.Component;

import com.cartati.commons.card.Luhn;
import com.cartati.token.config.TokenProperties;

/**
 * Numéro de token : 16 chiffres comme un PAN (même format pour le terminal et le QR), clé de Luhn valide, mais
 * dans une plage réservée ({@code cartati.token.token-prefix}, 990000 par défaut) absente de la table BIN du
 * switch : un token ne peut jamais être routé comme une carte. Aucun lien calculable avec le PAN : chiffres
 * aléatoires (SecureRandom), la correspondance n'existe que dans le vault.
 */
@Component
public class TokenNumberGenerator {

    public static final int LENGTH = 16;

    private final String prefix;
    private final SecureRandom random = new SecureRandom();

    public TokenNumberGenerator(TokenProperties properties) {
        this.prefix = properties.tokenPrefix();
    }

    public String next() {
        StringBuilder digits = new StringBuilder(prefix);
        while (digits.length() < LENGTH - 1) {
            digits.append(random.nextInt(10));
        }
        return digits.append(Luhn.checkDigit(digits.toString())).toString();
    }
}
