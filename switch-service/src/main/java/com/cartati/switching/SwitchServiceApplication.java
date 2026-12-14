package com.cartati.switching;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Switch interbancaire (équipe B) : route chaque demande de l'acquéreur vers l'émetteur choisi par le BIN,
 * journalise toutes les transactions (PAN masqué) et protège l'écosystème d'un émetteur lent ou en panne.
 * Package {@code switching} : {@code switch} est un mot réservé de Java.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
// Relance des reversals sans accusé (ReversalRetryJob)
@EnableScheduling
public class SwitchServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(SwitchServiceApplication.class, args);
    }
}
