package com.cartati.switching.fault;

/**
 * Pannes simulées par le switch vers un émetteur (contrat : FaultType).
 * <ul>
 *   <li>{@link #SLOW_BANK} : délai ajouté avant l'appel ; au-delà du budget de 5 s, timeout → EN_ATTENTE + reversal ;</li>
 *   <li>{@link #BANK_DOWN} : l'émetteur ne répond plus (connexion refusée simulée) → BANQUE_INDISPONIBLE, le
 *       circuit s'ouvre ;</li>
 *   <li>{@link #LOST_RESPONSE} : l'émetteur traite la demande, sa réponse est perdue → EN_ATTENTE + reversal ;</li>
 *   <li>{@link #DUPLICATE_MESSAGE} : chaque autorisation part deux fois en parallèle → l'émetteur ne débite qu'une fois ;</li>
 *   <li>{@link #NONE} : retour à la normale (jamais stocké).</li>
 * </ul>
 */
public enum FaultType {
    NONE, SLOW_BANK, BANK_DOWN, LOST_RESPONSE, DUPLICATE_MESSAGE
}
