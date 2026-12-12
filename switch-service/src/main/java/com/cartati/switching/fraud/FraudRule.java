package com.cartati.switching.fraud;

/** Règle anti-fraude déclenchée (journalisée et comptée ; le client ne voit que FRAUDE_SUSPECTEE). */
public enum FraudRule {
    /** Montant au-delà du seuil {@code cartati.switch.fraud.unusual-amount}. */
    UNUSUAL_AMOUNT,
    /** Trop de demandes pour la même carte dans la fenêtre (compteur Redis). */
    VELOCITY,
    /** Même carte dans un autre pays il y a moins de {@code country-window} : déplacement impossible. */
    COUNTRY_MISMATCH
}
