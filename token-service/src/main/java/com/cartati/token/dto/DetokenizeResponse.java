package com.cartati.token.dto;

import java.util.UUID;

/** PAN retrouvé, pour le switch seulement (contrat : DetokenizeResponse). Jamais journalisé. */
public record DetokenizeResponse(UUID transactionId, UUID cardId, CardData card) {

    @Override
    public String toString() {
        return "DetokenizeResponse[tx=" + transactionId + ", card=" + card + "]";
    }
}
