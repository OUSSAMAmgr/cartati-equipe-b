package com.cartati.token.dto;

import java.time.Instant;

/** Contenu du QR code (contrat : Cryptogram). Jamais de PAN ; {@link #toString()} masque le cryptogramme. */
public record CryptogramView(
        String token,
        String cryptogram,
        long atc,
        long amount,
        Instant issuedAt,
        Instant expiresAt
) {

    @Override
    public String toString() {
        return "CryptogramView[token=***, cryptogram=***, atc=" + atc + ", amount=" + amount + "]";
    }
}
