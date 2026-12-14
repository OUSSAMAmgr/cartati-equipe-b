package com.cartati.switching.fault;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * État de la résilience vers un émetteur (contrat : CircuitState). Les taux valent -1 tant que la fenêtre
 * glissante n'a pas atteint le nombre minimal d'appels. {@code faultMode} : panne injectée en cours, s'il y en a une.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CircuitStateView(
        String issuerId,
        String state,
        float failureRate,
        float slowCallRate,
        int bufferedCalls,
        int failedCalls,
        long notPermittedCalls,
        int bulkheadAvailable,
        int bulkheadMax,
        FaultModeView faultMode
) {
}
