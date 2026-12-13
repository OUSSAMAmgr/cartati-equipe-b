package com.cartati.token.exception;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 400 {@code VALIDATION_ERROR} : {@code X-Transaction-Id} différent du transactionId du corps. */
public class TransactionIdMismatchException extends BusinessException {

    public TransactionIdMismatchException() {
        super("VALIDATION_ERROR", HttpStatus.BAD_REQUEST, "L'en-tête X-Transaction-Id doit être égal au transactionId");
    }
}
