package com.cartati.token;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Token vault du portefeuille mobile (équipe B) : le téléphone ne détient qu'un token, jamais le PAN. Chaque
 * paiement utilise un cryptogramme à usage unique (HMAC du token, du montant, de l'ATC et de l'horodatage) que
 * le switch fait vérifier ici avant d'appeler l'émetteur : un QR rejoué est refusé sans toucher au solde.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class TokenServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(TokenServiceApplication.class, args);
    }
}
