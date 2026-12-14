package com.cartati.switching.issuer;

import com.cartati.switching.domain.IssuerDecision;

/** Issue d'un appel résilient à un émetteur : le switch en déduit le statut journalisé. */
public sealed interface IssuerOutcome {

    /** Réponse explicite de l'émetteur : seule voie vers AUTORISEE. */
    record Decided(IssuerDecision decision) implements IssuerOutcome {
    }

    /** Pas de réponse exploitable dans le budget de 5 s : la demande a peut-être été traitée → EN_ATTENTE + reversal. */
    record TimedOut(String reason) implements IssuerOutcome {
    }

    /** Demande certainement pas traitée (circuit ouvert, bulkhead plein, connexion refusée, 5xx) → BANQUE_INDISPONIBLE. */
    record Unavailable(String reason) implements IssuerOutcome {
    }

    /** Refus fonctionnel de l'émetteur (4xx) avec son code de ProblemDetail (ex. CARTE_INCONNUE). */
    record Rejected(int httpStatus, String code) implements IssuerOutcome {
    }
}
