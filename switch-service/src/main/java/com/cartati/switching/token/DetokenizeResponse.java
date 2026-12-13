package com.cartati.switching.token;

import java.util.UUID;

import com.cartati.switching.dto.CardData;

/** PAN retrouvé par le token-service (contrat : DetokenizeResponse) ; transmis à l'émetteur, jamais journalisé. */
public record DetokenizeResponse(UUID transactionId, UUID cardId, CardData card) {
}
