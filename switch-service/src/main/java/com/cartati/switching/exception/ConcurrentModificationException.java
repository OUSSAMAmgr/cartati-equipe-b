package com.cartati.switching.exception;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 409 {@code MODIFICATION_CONCURRENTE} : l'entrée du journal a changé pendant la requête (@Version). */
public class ConcurrentModificationException extends BusinessException {

    public ConcurrentModificationException(Throwable cause) {
        super("MODIFICATION_CONCURRENTE", HttpStatus.CONFLICT,
                "La transaction a été modifiée en même temps, réessayer", cause);
    }
}
