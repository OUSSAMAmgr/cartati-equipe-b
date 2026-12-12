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
 */
@ConfigurationProperties("cartati.switch")
public record SwitchProperties(
        @DefaultValue("PT10M") Duration binCacheTtl,
        @DefaultValue("PT5S") Duration issuerTimeout,
        @DefaultValue("PT1S") Duration issuerConnectTimeout,
        Map<String, Issuer> issuers
) {

    public SwitchProperties {
        issuers = issuers == null ? Map.of() : Map.copyOf(issuers);
    }

    /**
     * @param baseUrl {@code lb://issuer-service} (Eureka, environnement commun) ou une URL directe
     *                ({@code http://localhost:8085} : vrai service ou stub WireMock en local)
     */
    public record Issuer(String baseUrl) {
    }
}
