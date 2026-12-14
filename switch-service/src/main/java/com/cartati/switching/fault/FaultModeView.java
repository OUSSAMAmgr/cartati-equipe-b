package com.cartati.switching.fault;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Panne active (contrat : FaultMode). {@code activatedBy} = identifiant (sub) du testeur de résilience. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FaultModeView(
        String issuerId,
        FaultType mode,
        Integer delayMs,
        Instant activatedAt,
        Instant expiresAt,
        String activatedBy
) {

    static FaultModeView of(FaultMode fault) {
        return new FaultModeView(fault.getIssuerId(), fault.getMode(), fault.getDelayMs(), fault.getActivatedAt(),
                fault.getExpiresAt(), fault.getActivatedBy());
    }
}
