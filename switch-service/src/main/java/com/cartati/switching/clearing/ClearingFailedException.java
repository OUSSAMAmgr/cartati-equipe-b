package com.cartati.switching.clearing;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 500 {@code COMPENSATION_ECHOUEE} : le job de compensation a échoué (le fichier est marqué FAILED). */
public class ClearingFailedException extends BusinessException {

    public ClearingFailedException(String issuerId, String reason) {
        super("COMPENSATION_ECHOUEE", HttpStatus.INTERNAL_SERVER_ERROR,
                "Compensation de " + issuerId + " en échec : " + reason);
    }
}
