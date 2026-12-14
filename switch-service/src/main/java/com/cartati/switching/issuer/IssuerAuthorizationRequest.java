package com.cartati.switching.issuer;

import java.time.Instant;
import java.util.UUID;

import com.cartati.switching.domain.Channel;
import com.cartati.switching.dto.CardData;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Demande transmise à l'émetteur (contrat issuer.yaml : IssuerAuthorizationRequest). transactionId inchangé. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record IssuerAuthorizationRequest(
        UUID transactionId,
        long amount,
        String currency,
        Channel channel,
        String merchantId,
        String merchantName,
        String merchantCountry,
        CardData card,
        boolean tokenized,
        Instant requestedAt
) {
}
