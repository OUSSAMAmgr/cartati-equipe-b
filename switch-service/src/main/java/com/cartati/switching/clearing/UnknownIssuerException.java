package com.cartati.switching.clearing;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 422 {@code EMETTEUR_INCONNU} : aucun émetteur de ce nom n'est configuré dans le switch. */
public class UnknownIssuerException extends BusinessException {

    public UnknownIssuerException(String issuerId) {
        super("EMETTEUR_INCONNU", HttpStatus.UNPROCESSABLE_ENTITY, "Émetteur inconnu du switch : " + issuerId);
    }
}
