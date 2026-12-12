package com.cartati.switching.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 404 {@code TRANSACTION_INCONNUE} : transactionId absent du journal du switch. */
public class TransactionNotFoundException extends BusinessException {

    public TransactionNotFoundException(UUID transactionId) {
        super("TRANSACTION_INCONNUE", HttpStatus.NOT_FOUND, "Transaction inconnue : " + transactionId);
    }
}
