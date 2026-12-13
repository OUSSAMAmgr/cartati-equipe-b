package com.cartati.switching.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Boot 3.3 (Spring Batch 5.1) déclare un {@code jobRegistryBeanPostProcessor}. Ce post-processeur force la
 * création très tôt de ses dépendances, jusqu'au {@code MeterRegistry} (via Redis/Lettuce) : le registre n'est
 * alors plus traité par Spring Boot et les {@code MeterBinder} (JVM, outbox de commons...) ne lui sont jamais
 * attachés. Le switch n'utilise pas de {@code JobRegistry} (le job de compensation est lancé directement) :
 * on retire cette définition. Prouvé par {@code MetricsExposureIntegrationTest}.
 */
@Configuration(proxyBeanMethods = false)
public class BatchRegistryConfig {

    static final String JOB_REGISTRY_BPP = "jobRegistryBeanPostProcessor";

    /** Statique : exécuté avant l'instanciation des autres beans. */
    @Bean
    static BeanFactoryPostProcessor removeJobRegistryBeanPostProcessor() {
        return beanFactory -> {
            if (beanFactory instanceof BeanDefinitionRegistry registry
                    && registry.containsBeanDefinition(JOB_REGISTRY_BPP)) {
                registry.removeBeanDefinition(JOB_REGISTRY_BPP);
            }
        };
    }
}
