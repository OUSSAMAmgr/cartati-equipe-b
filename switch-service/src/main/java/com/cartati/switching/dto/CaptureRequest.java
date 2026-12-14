package com.cartati.switching.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Corps de {@code POST /api/switch/captures} (contrat switch.yaml : CaptureRequest). Montant en centimes. */
public record CaptureRequest(
        @NotNull UUID transactionId,
        @NotNull @Positive Long amount
) {
}
