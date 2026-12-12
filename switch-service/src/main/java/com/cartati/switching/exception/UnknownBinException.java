package com.cartati.switching.exception;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 422 {@code BIN_INCONNU} : aucun émetteur ne sert ce BIN (6 premiers chiffres, pas un PAN : on peut l'afficher). */
public class UnknownBinException extends BusinessException {

    public UnknownBinException(String bin) {
        super("BIN_INCONNU", HttpStatus.UNPROCESSABLE_ENTITY, "Aucun émetteur pour le BIN " + bin);
    }
}
