package com.cartati.switching.support;

import java.time.Instant;
import java.util.UUID;

import com.cartati.switching.domain.Channel;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.dto.CardData;
import com.cartati.switching.dto.WalletData;

/** Demandes de test. BIN 453210 = BANK_C (migration V1). PAN fictifs (le switch ne contrôle pas Luhn : c'est le rôle de l'émetteur). */
public final class SwitchFixtures {

    /** BIN de la banque C, servi par la migration V1. */
    public static final String BANK_C_PAN = "4532100000000010";
    /** Token du portefeuille (plage réservée 990000 du token-service). */
    public static final String WALLET_TOKEN = "9900001234567893";
    /** BIN 999999 : aucun émetteur. */
    public static final String UNKNOWN_BIN_PAN = "9999990000000008";

    private SwitchFixtures() {
    }

    public static AuthorizationRequest request(UUID transactionId, long amount) {
        return request(transactionId, amount, BANK_C_PAN, Channel.POS);
    }

    public static AuthorizationRequest request(UUID transactionId, long amount, String pan, Channel channel) {
        return new AuthorizationRequest(transactionId, "BANK_A", "MERCHANT-1", "Boutique test", "MA", amount,
                "MAD", channel, new CardData(pan, 12, 2030, "123"), null, Instant.parse("2026-12-12T10:00:00Z"));
    }

    /** Paiement WALLET : QR du portefeuille (token, cryptogramme, ATC), sans carte. */
    public static AuthorizationRequest walletRequest(UUID transactionId, long amount, String cryptogram, long atc) {
        return new AuthorizationRequest(transactionId, "BANK_A", "MERCHANT-1", "Boutique test", "MA", amount,
                "MAD", Channel.WALLET, null, new WalletData(WALLET_TOKEN, cryptogram, atc),
                Instant.parse("2026-12-12T10:00:00Z"));
    }
}
