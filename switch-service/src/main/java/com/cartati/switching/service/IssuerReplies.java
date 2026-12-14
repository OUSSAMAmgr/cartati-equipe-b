package com.cartati.switching.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.cartati.switching.exception.BankUnavailableException;
import com.cartati.switching.exception.IssuerRejectedException;
import com.cartati.switching.issuer.IssuerReply;

/**
 * Traduction des échecs d'une opération après l'autorisation (capture, annulation, remboursement) : un refus
 * fonctionnel de l'émetteur (404, 409, 422) est relayé avec son code ; tout le reste (pas de réponse, émetteur
 * injoignable, requête refusée à l'entrée) devient 503 BANQUE_INDISPONIBLE, le journal ne change pas et
 * l'opération, idempotente de bout en bout, peut être redemandée.
 */
final class IssuerReplies {

    private static final Logger log = LoggerFactory.getLogger(IssuerReplies.class);

    private IssuerReplies() {
    }

    static RuntimeException failure(IssuerReply<?> reply, String operation) {
        return switch (reply) {
            case IssuerReply.Rejected<?> r when r.httpStatus() == 404 || r.httpStatus() == 409
                    || r.httpStatus() == 422 -> new IssuerRejectedException(r.httpStatus(), r.code());
            case IssuerReply.Rejected<?> r -> {
                log.error("{} rejetée par l'émetteur ({} {}) : à corriger côté switch", operation, r.httpStatus(), r.code());
                yield new BankUnavailableException(operation + " refusée par l'émetteur, réessayer plus tard");
            }
            case IssuerReply.TimedOut<?> t -> new BankUnavailableException(operation + " sans réponse de l'émetteur : "
                    + "à redemander (idempotent)");
            case IssuerReply.Unavailable<?> u -> new BankUnavailableException("Émetteur indisponible pour la "
                    + operation.toLowerCase(java.util.Locale.ROOT));
            case IssuerReply.Success<?> s -> throw new IllegalArgumentException("pas un échec : " + s);
        };
    }
}
