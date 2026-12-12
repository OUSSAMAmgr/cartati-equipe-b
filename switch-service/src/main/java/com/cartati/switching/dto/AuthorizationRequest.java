package com.cartati.switching.dto;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import com.cartati.switching.domain.Channel;
import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Demande d'autorisation de l'acquéreur (contrat : AuthorizationRequest). Montant en centimes ({@code Long} :
 * {@code 12.5} est refusé, 400 MALFORMED_REQUEST). Devise unique MAD (défaut).
 * Paiement WALLET (données {@code wallet}, détokenisation par le token-service) : lot L15 ; d'ici là la carte
 * est obligatoire et le canal WALLET refusé (400).
 */
public record AuthorizationRequest(
        @NotNull UUID transactionId,
        @Size(max = 32) String acquirerId,
        @NotBlank @Size(max = 64) String merchantId,
        @Size(max = 120) String merchantName,
        @Pattern(regexp = "^[A-Z]{2}$") String merchantCountry,
        @NotNull @Positive Long amount,
        @Pattern(regexp = "MAD") String currency,
        @NotNull Channel channel,
        @NotNull @Valid CardData card,
        @NotNull Instant requestedAt
) {

    public static final String DEFAULT_CURRENCY = "MAD";

    public String currencyOrDefault() {
        return currency == null ? DEFAULT_CURRENCY : currency;
    }

    @JsonIgnore
    @AssertTrue(message = "le paiement WALLET n'est pas encore disponible (token-service, lot L15)")
    public boolean isChannelSupported() {
        return channel != Channel.WALLET;
    }

    /** Contrat : le CVV est obligatoire en ECOMMERCE et POS. */
    @JsonIgnore
    @AssertTrue(message = "le CVV est obligatoire pour ce canal")
    public boolean isCvvPresentWhenRequired() {
        return channel == null || card == null || channel == Channel.WALLET || card.cvv() != null;
    }
}
