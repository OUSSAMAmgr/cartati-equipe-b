package com.cartati.switching.issuer;

/**
 * Échec d'un appel à un émetteur, classé selon ce que le switch sait de la demande :
 * <ul>
 *   <li>{@link Kind#NOT_DELIVERED} : certainement pas traitée (connexion refusée, 5xx) → REFUSEE BANQUE_INDISPONIBLE ;</li>
 *   <li>{@link Kind#AMBIGUOUS} : peut-être traitée (délai de lecture dépassé, connexion coupée, réponse
 *       illisible) → EN_ATTENTE ISSUER_TIMEOUT + reversal, jamais AUTORISEE ;</li>
 *   <li>{@link Kind#REJECTED} : refus fonctionnel de l'émetteur (4xx, ex. 404 CARTE_INCONNUE), émetteur sain :
 *       ignoré par le circuit breaker.</li>
 * </ul>
 */
public class IssuerCallException extends RuntimeException {

    public enum Kind { NOT_DELIVERED, AMBIGUOUS, REJECTED }

    private final Kind kind;
    private final int httpStatus;
    private final String code;

    IssuerCallException(Kind kind, int httpStatus, String code, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public Kind kind() {
        return kind;
    }

    public int httpStatus() {
        return httpStatus;
    }

    /** {@code code} du ProblemDetail de l'émetteur (ex. CARTE_INCONNUE), ou null. */
    public String code() {
        return code;
    }

    /** Erreur technique côté émetteur, comptée par le circuit breaker (un REJECTED ne l'est pas). */
    public boolean isIssuerFailure() {
        return kind != Kind.REJECTED;
    }
}
