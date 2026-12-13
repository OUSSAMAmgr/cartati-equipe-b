package com.cartati.switching.token;

import com.cartati.switching.dto.CardData;

/** Issue de la détokenisation d'un paiement WALLET. */
public sealed interface Detokenization {

    /** Cryptogramme accepté et consommé : la carte à transmettre à l'émetteur (sans CVV). */
    record Accepted(CardData card) implements Detokenization {
    }

    /**
     * Refus du token-service (422 : cryptogramme rejoué, invalide, expiré, token inactif ; 404 : token inconnu) :
     * le switch refuse FRAUDE_SUSPECTEE sans appeler l'émetteur.
     */
    record Refused(String code) implements Detokenization {
    }

    /** Token-service injoignable, lent (> 1 s), en erreur ou circuit ouvert : BANQUE_INDISPONIBLE, aucun débit. */
    record Unavailable(String reason) implements Detokenization {
    }
}
