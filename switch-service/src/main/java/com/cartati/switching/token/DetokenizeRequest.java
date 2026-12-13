package com.cartati.switching.token;

import java.util.UUID;

/** Demande envoyée au token-service (contrat token.yaml : DetokenizeRequest). */
public record DetokenizeRequest(UUID transactionId, String token, String cryptogram, long atc, long amount) {

    @Override
    public String toString() {
        return "DetokenizeRequest[tx=" + transactionId + ", token=***, cryptogram=***, atc=" + atc + "]";
    }
}
