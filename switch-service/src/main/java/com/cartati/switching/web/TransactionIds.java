package com.cartati.switching.web;

import java.util.Optional;
import java.util.UUID;

import org.springframework.http.ResponseEntity;

import com.cartati.commons.web.TransactionContext;
import com.cartati.switching.exception.TransactionIdMismatchException;

/** En-têtes communs des réponses et contrôle « un seul transactionId de A jusqu'à C ». */
final class TransactionIds {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

    private TransactionIds() {
    }

    /** Un en-tête présent doit désigner le transactionId de la requête. */
    static void requireSame(String header, String headerName, UUID transactionId) {
        if (header != null && !TransactionContext.parse(header).equals(Optional.of(transactionId))) {
            throw new TransactionIdMismatchException(headerName);
        }
    }

    static <T> ResponseEntity<T> respond(T body, boolean replayed, UUID transactionId) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok().header(TransactionContext.HEADER, transactionId.toString());
        if (replayed) {
            builder.header(IDEMPOTENT_REPLAYED, "true");
        }
        return builder.body(body);
    }
}
