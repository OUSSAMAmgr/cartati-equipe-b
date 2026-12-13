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
 * Exactement un de {@code card} (ECOMMERCE, POS) ou {@code wallet} (WALLET : QR du portefeuille, PAN retrouvé
 * par le token-service avant l'émetteur, lot L15).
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
        @Valid CardData card,
        @Valid WalletData wallet,
        @NotNull Instant requestedAt
) {

    public static final String DEFAULT_CURRENCY = "MAD";

    public String currencyOrDefault() {
        return currency == null ? DEFAULT_CURRENCY : currency;
    }

    /** Contrat : la carte pour ECOMMERCE et POS, le QR (wallet) pour WALLET, jamais les deux. */
    @JsonIgnore
    @AssertTrue(message = "carte obligatoire (et seule) en ECOMMERCE et POS, wallet obligatoire (et seul) en WALLET")
    public boolean isPaymentDataConsistent() {
        if (channel == null) {
            return true;
        }
        return channel == Channel.WALLET ? wallet != null && card == null : card != null && wallet == null;
    }

    public boolean paysByWallet() {
        return channel == Channel.WALLET && wallet != null;
    }

    /**
     * La même demande, complétée par la carte retrouvée par le token-service (PAN, expiration, sans CVV) : le
     * QR reste attaché (empreinte d'idempotence inchangée).
     */
    public AuthorizationRequest withDetokenizedCard(CardData detokenized) {
        return new AuthorizationRequest(transactionId, acquirerId, merchantId, merchantName, merchantCountry, amount,
                currency, channel, detokenized, wallet, requestedAt);
    }

    /** Contrat : le CVV est obligatoire en ECOMMERCE et POS. */
    @JsonIgnore
    @AssertTrue(message = "le CVV est obligatoire pour ce canal")
    public boolean isCvvPresentWhenRequired() {
        return channel == null || card == null || channel == Channel.WALLET || card.cvv() != null;
    }
}
