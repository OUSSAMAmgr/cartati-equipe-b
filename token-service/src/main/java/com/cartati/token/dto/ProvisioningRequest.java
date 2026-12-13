package com.cartati.token.dto;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.cartati.commons.card.Luhn;
import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Enregistrement d'une carte dans le portefeuille, envoyé par l'émetteur (contrat : ProvisioningRequest).
 * {@code userId} : compte du porteur (claim sub), propriétaire du token côté app.
 */
public record ProvisioningRequest(
        @NotNull UUID cardId,
        @NotNull UUID cardholderId,
        UUID userId,
        @NotBlank @Size(max = 128) String deviceId,
        @NotNull @Valid CardData card
) {

    /** Un PAN dont la clé de Luhn est fausse n'est pas une carte : 400 VALIDATION_ERROR. */
    @JsonIgnore
    @AssertTrue(message = "numéro de carte invalide (clé de Luhn)")
    public boolean isPanValid() {
        return card == null || card.pan() == null || Luhn.isValid(card.pan());
    }
}
