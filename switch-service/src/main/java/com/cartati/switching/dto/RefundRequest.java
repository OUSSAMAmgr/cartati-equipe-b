package com.cartati.switching.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Corps de {@code POST /api/switch/refunds} (contrat switch.yaml : RefundRequest). Montant en centimes. */
public record RefundRequest(
        @NotNull UUID refundId,
        @NotNull UUID transactionId,
        @NotNull @Positive Long amount
) {
}
