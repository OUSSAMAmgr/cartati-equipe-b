package com.cartati.switching.exception;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/**
 * 503 {@code BANQUE_INDISPONIBLE} : émetteur injoignable ou muet pour une opération hors autorisation (capture,
 * annulation, remboursement). Le journal ne change pas ; l'opération, idempotente, peut être redemandée.
 */
public class BankUnavailableException extends BusinessException {

    public BankUnavailableException(String detail) {
        super("BANQUE_INDISPONIBLE", HttpStatus.SERVICE_UNAVAILABLE, detail);
    }
}
