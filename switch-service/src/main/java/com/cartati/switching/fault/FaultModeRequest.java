package com.cartati.switching.fault;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Panne demandée par le testeur de résilience (contrat : FaultModeRequest).
 *
 * @param issuerId        émetteur visé (ex. BANK_C) ou {@code ALL}
 * @param delayMs         obligatoire pour SLOW_BANK, ignoré sinon
 * @param durationSeconds levée automatique après ce délai (sans limite si absent)
 */
public record FaultModeRequest(
        @NotBlank @Size(max = 32) String issuerId,
        @NotNull FaultType mode,
        @Min(0) @Max(60000) Integer delayMs,
        @Min(1) @Max(3600) Integer durationSeconds
) {

    public static final String ALL = "ALL";
}
