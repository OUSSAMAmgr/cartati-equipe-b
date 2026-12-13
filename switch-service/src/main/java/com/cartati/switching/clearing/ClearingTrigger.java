package com.cartati.switching.clearing;

/** Origine d'un fichier : batch du soir (un seul par émetteur et par journée) ou console. */
public enum ClearingTrigger {
    SCHEDULED,
    MANUAL
}
