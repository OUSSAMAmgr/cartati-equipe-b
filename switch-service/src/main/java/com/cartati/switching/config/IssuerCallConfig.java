package com.cartati.switching.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Threads des appels aux émetteurs : un thread virtuel par appel (attente réseau sans bloquer de thread système). */
@Configuration
public class IssuerCallConfig {

    @Bean(destroyMethod = "shutdownNow")
    public ExecutorService issuerCallExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
