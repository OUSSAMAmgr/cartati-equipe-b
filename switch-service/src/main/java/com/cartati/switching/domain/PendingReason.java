package com.cartati.switching.domain;

/**
 * Pourquoi une transaction est EN_ATTENTE (contrat : PendingReason) : OTP_REQUIRED (décidé par l'émetteur) ou
 * ISSUER_TIMEOUT (le switch n'a pas eu de réponse à temps ; un reversal suit, jamais AUTORISEE par défaut).
 */
public enum PendingReason {
    OTP_REQUIRED, ISSUER_TIMEOUT
}
