package com.cartati.switching.event;

/** Résultat d'un reversal chez l'émetteur (contrat events.yaml et issuer.yaml). */
public enum ReversalResult {
    RELEASED, ALREADY_REVERSED, NOTHING_TO_RELEASE, TOMBSTONED
}
