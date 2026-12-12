package com.cartati.switching.fault;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 400 {@code MODE_PANNE_INVALIDE} : émetteur inconnu, ou SLOW_BANK sans délai. */
public class InvalidFaultModeException extends BusinessException {

    public InvalidFaultModeException(String message) {
        super("MODE_PANNE_INVALIDE", HttpStatus.BAD_REQUEST, message);
    }
}
