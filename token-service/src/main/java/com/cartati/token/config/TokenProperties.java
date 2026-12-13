package com.cartati.token.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Paramètres du token-service (préfixe {@code cartati.token}).
 *
 * @param crypto              clés secrètes (variables d'environnement)
 * @param cryptogramTtl       validité d'un cryptogramme (contrat : 60 s)
 * @param tokenPrefix         premiers chiffres des tokens, plage absente de la table BIN du switch
 * @param provisioningClients services (claim {@code sub}) autorisés à enregistrer une carte : l'émetteur
 * @param detokenizeClients   services autorisés à retrouver le PAN d'un token : le switch
 */
@ConfigurationProperties("cartati.token")
public record TokenProperties(
        Crypto crypto,
        @DefaultValue("PT60S") Duration cryptogramTtl,
        @DefaultValue("990000") String tokenPrefix,
        @DefaultValue("issuer-service") List<String> provisioningClients,
        @DefaultValue("switch-service") List<String> detokenizeClients
) {

    public TokenProperties {
        if (tokenPrefix == null || !tokenPrefix.matches("[0-9]{6}")) {
            throw new IllegalStateException("cartati.token.token-prefix : 6 chiffres attendus");
        }
    }

    /**
     * @param panEncryptionKey AES-256-GCM du PAN au repos ({@code PAN_ENCRYPTION_KEY}, base64 32 octets)
     * @param panHmacKey       empreinte HMAC-SHA256 du PAN ({@code PAN_HMAC_KEY})
     * @param cryptogramKey    signature HMAC-SHA256 des cryptogrammes ({@code CRYPTOGRAM_KEY})
     */
    public record Crypto(String panEncryptionKey, String panHmacKey, String cryptogramKey) {
    }
}
