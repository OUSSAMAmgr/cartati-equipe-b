package com.cartati.token.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/** Demande de cryptogramme pour un paiement (contrat : CryptogramRequest). Montant en centimes. */
public record CryptogramRequest(
        @NotNull @Positive Long amount,
        @Pattern(regexp = "MAD") String currency
) {

    public String currencyOrDefault() {
        return currency == null ? "MAD" : currency;
    }
}
