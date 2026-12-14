package com.cartati.switching.domain;

/**
 * Avancement du reversal d'une transaction (contrat : TransactionView.reversalStatus).
 * PENDING : timeout vers l'émetteur, reversal publié (outbox + Kafka) et republié jusqu'à l'accusé ;
 * ACKNOWLEDGED : accusé de l'émetteur reçu (payment.status, source ISSUER).
 */
public enum ReversalStatus {
    NONE, PENDING, ACKNOWLEDGED
}
