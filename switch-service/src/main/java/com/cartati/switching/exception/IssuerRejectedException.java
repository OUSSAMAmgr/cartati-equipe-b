package com.cartati.switching.exception;

import java.util.Objects;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/**
 * Refus fonctionnel de l'émetteur (404, 409, 422) relayé tel quel à l'acquéreur, avec son {@code code}
 * (ex. TRANSITION_INTERDITE, REMBOURSEMENT_EXCESSIF) : C fait foi sur l'état de la transaction et des soldes.
 */
public class IssuerRejectedException extends BusinessException {

    public IssuerRejectedException(int httpStatus, String code) {
        super(Objects.requireNonNullElse(code, "BANQUE_INDISPONIBLE"), HttpStatus.valueOf(httpStatus),
                "Refus de l'émetteur : " + code);
    }
}
