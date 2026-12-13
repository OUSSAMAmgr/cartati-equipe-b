package com.cartati.token.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Données de carte (contrat : CardData). Reçues de l'émetteur au provisioning, renvoyées au switch à la
 * détokenisation, jamais au téléphone. Le CVV éventuel n'est jamais stocké (et jamais renvoyé : le paiement
 * WALLET s'en passe, le cryptogramme le remplace). {@link #toString()} ne montre ni PAN ni CVV.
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
