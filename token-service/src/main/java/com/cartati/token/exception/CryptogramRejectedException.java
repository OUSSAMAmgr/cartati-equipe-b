package com.cartati.token.exception;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/**
 * 422 : détokenisation refusée. Le switch répond alors REFUSEE / FRAUDE_SUSPECTEE sans appeler l'émetteur.
 */
public class CryptogramRejectedException extends BusinessException {

    public static final String TOKEN_INACTIF = "TOKEN_INACTIF";
    public static final String INVALIDE = "CRYPTOGRAMME_INVALIDE";
    public static final String EXPIRE = "CRYPTOGRAMME_EXPIRE";
    public static final String REJOUE = "CRYPTOGRAMME_REJOUE";

    public CryptogramRejectedException(String code, String message) {
        super(code, HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
