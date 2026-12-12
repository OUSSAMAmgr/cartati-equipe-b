package com.cartati.switching.issuer;

/**
 * Issue d'un appel résilient à un émetteur pour une opération après l'autorisation (capture, annulation,
 * remboursement). Ces opérations sont idempotentes chez l'émetteur : une issue incertaine se rejoue sans risque.
 */
public sealed interface IssuerReply<T> {

    /** Réponse 2xx cohérente de l'émetteur. */
    record Success<T>(T body) implements IssuerReply<T> {
    }

    /** Pas de réponse exploitable dans le budget : l'opération a peut-être été faite, à redemander. */
    record TimedOut<T>(String reason) implements IssuerReply<T> {
    }

    /** Demande certainement pas traitée (circuit ouvert, bulkhead plein, connexion refusée, 5xx). */
    record Unavailable<T>(String reason) implements IssuerReply<T> {
    }

    /** Refus fonctionnel de l'émetteur (4xx) avec le code de son ProblemDetail (ex. TRANSITION_INTERDITE). */
    record Rejected<T>(int httpStatus, String code) implements IssuerReply<T> {
    }
}
