package com.cartati.switching.config;

import java.time.Duration;
import java.time.LocalTime;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Paramètres du switch (préfixe {@code cartati.switch}).
 *
 * @param binCacheTtl          durée de vie du cache Redis BIN → émetteur
 * @param issuerTimeout        budget B→C du contrat (5 s) : TimeLimiter ET timeout de lecture du RestClient
 * @param issuerConnectTimeout délai d'ouverture de la connexion vers un émetteur
 * @param issuers              émetteurs connus, par identifiant (celui de la table bin_ranges, ex. BANK_C)
 * @param reversal             relance des reversals restés sans accusé de l'émetteur
 * @param faultRefresh         fraîcheur des pannes lues en base par chaque réplique (mode panne, lot L11)
 * @param fraud                règles anti-fraude (lot L11)
 * @param clearing             compensation du soir (lot L14)
 * @param tokenService         token-service : détokenisation des paiements WALLET (lot L15)
 */
@ConfigurationProperties("cartati.switch")
public record SwitchProperties(
        @DefaultValue("PT10M") Duration binCacheTtl,
        @DefaultValue("PT5S") Duration issuerTimeout,
        @DefaultValue("PT1S") Duration issuerConnectTimeout,
        Map<String, Issuer> issuers,
        @DefaultValue Reversal reversal,
        @DefaultValue("PT1S") Duration faultRefresh,
        @DefaultValue Fraud fraud,
        @DefaultValue Clearing clearing,
        @DefaultValue TokenService tokenService
) {

    public SwitchProperties {
        issuers = issuers == null ? Map.of() : Map.copyOf(issuers);
    }

    /**
     * @param retryEnabled faux : pas de relance automatique (tests)
     * @param retryAfter   un reversal sans accusé depuis ce délai est republié (nouvel eventId, attempt + 1)
     * @param checkEvery   fréquence de la recherche des reversals sans accusé
     * @param batchSize    reversals republiés au plus par passage
     */
    public record Reversal(
            @DefaultValue("true") boolean retryEnabled,
            @DefaultValue("PT1M") Duration retryAfter,
            @DefaultValue("PT30S") Duration checkEvery,
            @DefaultValue("50") int batchSize
    ) {
    }

    /**
     * Anti-fraude simple, évaluée avant l'appel à l'émetteur ; une règle déclenchée → REFUSEE FRAUDE_SUSPECTEE.
     *
     * @param enabled        faux : aucune règle (déconseillé hors tests ciblés)
     * @param cardHashKey    clé HMAC-SHA256 (base64, 32 octets, {@code SWITCH_CARD_HASH_KEY}) de l'empreinte de
     *                       carte utilisée dans les clés Redis : jamais de PAN dans Redis
     * @param velocityMax    demandes au plus par carte dans {@code velocityWindow} ; au-delà, refus
     * @param velocityWindow fenêtre des compteurs de vélocité (Redis INCR + expiration)
     * @param unusualAmount  montant (centimes) au-delà duquel une demande est jugée inhabituelle
     * @param countryWindow  une carte vue dans un pays ne peut pas payer dans un autre pendant ce délai
     */
    public record Fraud(
            @DefaultValue("true") boolean enabled,
            String cardHashKey,
            @DefaultValue("20") int velocityMax,
            @DefaultValue("PT1M") Duration velocityWindow,
            @DefaultValue("1000000") long unusualAmount,
            @DefaultValue("PT1H") Duration countryWindow
    ) {
    }

    /**
     * Compensation : un fichier par émetteur et par journée de compensation. La journée {@code D} couvre
     * {@code [D-1 cutoff, D cutoff)} en UTC. Le batch planifié ({@code cartati.switch.clearing.cron}, UTC) produit
     * le fichier de la dernière journée close.
     *
     * @param scheduleEnabled faux : pas de batch planifié (tests, ou déclenchement manuel seulement)
     * @param cutoff          heure de coupure UTC de la journée de compensation
     * @param chunkSize       lignes lues puis écrites par transaction dans l'étape d'extraction du job
     */
    public record Clearing(
            @DefaultValue("true") boolean scheduleEnabled,
            @DefaultValue("23:00") LocalTime cutoff,
            @DefaultValue("500") int chunkSize
    ) {
    }

    /**
     * @param baseUrl        {@code lb://token-service} (Eureka) ou une URL directe ({@code TOKEN_SERVICE_URL})
     * @param timeout        budget switch → token-service du contrat (1 s) : timeout de lecture
     * @param connectTimeout délai d'ouverture de la connexion
     */
    public record TokenService(
            @DefaultValue("lb://token-service") String baseUrl,
            @DefaultValue("PT1S") Duration timeout,
            @DefaultValue("PT0.5S") Duration connectTimeout
    ) {
    }

    /**
     * @param baseUrl {@code lb://issuer-service} (Eureka, environnement commun) ou une URL directe
     *                ({@code http://localhost:8085} : vrai service ou stub WireMock en local)
     */
    public record Issuer(String baseUrl) {
    }
}
