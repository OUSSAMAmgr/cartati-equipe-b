package com.cartati.token.support;

import java.util.UUID;

import com.cartati.commons.card.Luhn;
import com.cartati.token.dto.CardData;
import com.cartati.token.dto.ProvisioningRequest;

/** Données de test : PAN de la banque C (BIN 453210) à clé de Luhn valide, jamais de vraie carte. */
public final class TokenFixtures {

    public static final String PAN = withLuhn("453210123456789");

    private TokenFixtures() {
    }

    public static String withLuhn(String partial) {
        return partial + Luhn.checkDigit(partial);
    }

    public static ProvisioningRequest provisioning(UUID cardId, UUID userId, String deviceId) {
        return new ProvisioningRequest(cardId, UUID.randomUUID(), userId, deviceId,
                new CardData(PAN, 12, 2030, "123"));
    }
}
