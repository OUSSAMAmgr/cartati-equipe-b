package com.cartati.switching.clearing;

import java.util.UUID;

import org.springframework.http.HttpStatus;

import com.cartati.commons.error.BusinessException;

/** 404 {@code FICHIER_INCONNU} : fichier de compensation absent, ou pas encore prêt. */
public class ClearingFileNotFoundException extends BusinessException {

    public ClearingFileNotFoundException(UUID fileId) {
        super("FICHIER_INCONNU", HttpStatus.NOT_FOUND, "Fichier de compensation inconnu : " + fileId);
    }
}
