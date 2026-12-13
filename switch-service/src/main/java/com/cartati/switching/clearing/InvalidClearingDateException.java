package com.cartati.switching.clearing;

import java.time.LocalDate;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 400 {@code DATE_COMPENSATION_INVALIDE} : la journée de compensation demandée n'a pas encore commencé. */
public class InvalidClearingDateException extends BusinessException {

    public InvalidClearingDateException(LocalDate businessDate) {
        super("DATE_COMPENSATION_INVALIDE", HttpStatus.BAD_REQUEST,
                "La journée de compensation " + businessDate + " n'a pas encore commencé");
    }
}
