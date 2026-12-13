package com.cartati.switching.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaAdmin;

import com.cartati.commons.kafka.CartatiTopics;

/**
 * Topics publiés ou lus par le switch (contrat events.yaml), créés au démarrage avec leur DLT : le broker de
 * l'environnement commun refuse l'auto-création.
 */
@Configuration
public class KafkaTopicsConfig {

    @Bean
    public KafkaAdmin.NewTopics switchTopics(CartatiTopics topics) {
        return topics.declare(CartatiTopics.PAYMENT_REVERSAL, CartatiTopics.PAYMENT_STATUS,
                CartatiTopics.CLEARING_FILE_READY);
    }
}
