package com.cartati.switching.event;

/** Responsable d'un {@link PaymentStatusChanged} (contrat events.yaml) : chaque consommateur ne lit que l'autre. */
public enum EventSource {
    SWITCH, ISSUER
}
