package com.cartati.switching.domain;

/**
 * Avancement du reversal d'une transaction (contrat : TransactionView.reversalStatus).
 * PENDING : timeout vers l'émetteur, reversal à envoyer (outbox + Kafka, lot L10) ; ACKNOWLEDGED : accusé reçu.
 */
public enum ReversalStatus {
    NONE, PENDING, ACKNOWLEDGED
}
