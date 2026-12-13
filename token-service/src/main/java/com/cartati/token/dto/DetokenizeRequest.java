package com.cartati.token.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Demande du switch (contrat : DetokenizeRequest) : données du QR + montant du paiement. */
public record DetokenizeRequest(
        @NotNull UUID transactionId,
        @NotNull @Pattern(regexp = "^[0-9]{16}$") String token,
        @NotNull @Size(min = 16, max = 128) String cryptogram,
        @NotNull @Positive Long atc,
        @NotNull @Positive Long amount
) {

    @Override
    public String toString() {
        return "DetokenizeRequest[tx=" + transactionId + ", token=***, cryptogram=***, atc=" + atc + "]";
    }
}
