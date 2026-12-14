package com.cartati.token.exception;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;
import com.cartati.commons.security.CartatiJwt;

/** 401 {@code UNAUTHENTICATED} : aucun JWT dans le contexte (ne devrait pas arriver derrière la sécurité). */
public class UnauthenticatedException extends BusinessException {

    public UnauthenticatedException() {
        super(CartatiJwt.UNAUTHENTICATED, HttpStatus.UNAUTHORIZED, "Authentification requise");
    }
}
