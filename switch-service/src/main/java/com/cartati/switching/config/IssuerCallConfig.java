package com.cartati.switching.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.cartati.commons.tracing.TracingExecutors;

/**
 * Threads des appels aux émetteurs : un thread virtuel par appel (attente réseau sans bloquer de thread système).
 * Le contexte de trace de la requête suit la tâche (L16) : l'appel à l'émetteur, doublon du mode panne compris,
 * reste dans la trace du paiement.
 */
@Configuration
public class IssuerCallConfig {

    @Bean(destroyMethod = "shutdownNow")
    public ExecutorService issuerCallExecutor() {
        return TracingExecutors.propagating(Executors.newVirtualThreadPerTaskExecutor());
    }
}
