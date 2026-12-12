package com.cartati.switching.config;

import java.time.Duration;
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
 */
@ConfigurationProperties("cartati.switch")
public record SwitchProperties(
        @DefaultValue("PT10M") Duration binCacheTtl,
        @DefaultValue("PT5S") Duration issuerTimeout,
        @DefaultValue("PT1S") Duration issuerConnectTimeout,
        Map<String, Issuer> issuers,
        @DefaultValue Reversal reversal,
        @DefaultValue("PT1S") Duration faultRefresh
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
     * @param baseUrl {@code lb://issuer-service} (Eureka, environnement commun) ou une URL directe
     *                ({@code http://localhost:8085} : vrai service ou stub WireMock en local)
     */
    public record Issuer(String baseUrl) {
    }
}
