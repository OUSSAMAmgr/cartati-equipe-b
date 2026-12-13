package com.cartati.token.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.token.domain.TokenStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Token tel que vu par le téléphone et l'émetteur (contrat : TokenView) : jamais le PAN complet. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TokenView(
        String token,
        UUID cardId,
        String deviceId,
        String maskedPan,
        TokenStatus status,
        Long lastAtc,
        Instant createdAt
) {
}
