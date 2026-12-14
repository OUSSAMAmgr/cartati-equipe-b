package com.cartati.token.exception;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;
import com.cartati.commons.security.CartatiJwt;

/** 403 {@code FORBIDDEN_OPERATION} : token d'un autre porteur, ou service non autorisé pour cette opération. */
public class ForbiddenOperationException extends BusinessException {

    public ForbiddenOperationException(String message) {
        super(CartatiJwt.FORBIDDEN_OPERATION, HttpStatus.FORBIDDEN, message);
    }
}
