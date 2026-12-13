package com.cartati.switching.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Données de la carte reçues de l'acquéreur (contrat : CardData). Le PAN et le CVV ne font que traverser le
 * switch vers l'émetteur : jamais stockés ni journalisés, et {@link #toString()} ne les montre pas.
 * Pas de CVV en WALLET (carte retrouvée par le token-service) : champ omis, jamais {@code null} (contrat).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CardData(
        @NotNull @Pattern(regexp = "^[0-9]{13,19}$") String pan,
        @NotNull @Min(1) @Max(12) Integer expiryMonth,
        @NotNull @Min(2000) @Max(2099) Integer expiryYear,
        @Pattern(regexp = "^[0-9]{3,4}$") String cvv
) {

    @Override
    public String toString() {
        return "CardData[pan=***, expiry=" + expiryMonth + "/" + expiryYear + ", cvv=***]";
    }
}
