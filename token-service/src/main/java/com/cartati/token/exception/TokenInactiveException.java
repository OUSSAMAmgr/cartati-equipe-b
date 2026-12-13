package com.cartati.token.exception;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 409 {@code TOKEN_INACTIF} : cryptogramme demandé pour un token suspendu. */
public class TokenInactiveException extends BusinessException {

    public TokenInactiveException() {
        super(CryptogramRejectedException.TOKEN_INACTIF, HttpStatus.CONFLICT, "Token suspendu");
    }
}
