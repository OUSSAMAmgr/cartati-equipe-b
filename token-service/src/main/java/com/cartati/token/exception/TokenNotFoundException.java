package com.cartati.token.exception;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 404 {@code TOKEN_INCONNU}. */
public class TokenNotFoundException extends BusinessException {

    public TokenNotFoundException() {
        super("TOKEN_INCONNU", HttpStatus.NOT_FOUND, "Token inconnu");
    }
}
