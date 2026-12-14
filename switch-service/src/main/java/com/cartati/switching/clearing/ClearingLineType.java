package com.cartati.switching.clearing;

/** CAPTURE : l'émetteur doit le montant à l'acquéreur ; REFUND : l'acquéreur le doit à l'émetteur. */
public enum ClearingLineType {
    CAPTURE,
    REFUND
}
