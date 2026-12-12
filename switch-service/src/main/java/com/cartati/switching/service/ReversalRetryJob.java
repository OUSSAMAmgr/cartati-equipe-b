package com.cartati.switching.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.cartati.switching.config.SwitchProperties;

/**
 * Relance des reversals sans accusé : message perdu, émetteur arrêté, accusé en DLT... Le reversal est republié
 * jusqu'à l'accusé ; l'émetteur le traite de façon idempotente (jamais deux libérations).
 */
@Component
@ConditionalOnProperty(name = "cartati.switch.reversal.retry-enabled", havingValue = "true", matchIfMissing = true)
public class ReversalRetryJob {

    private static final Logger log = LoggerFactory.getLogger(ReversalRetryJob.class);

    private final TransactionJournal journal;
    private final SwitchProperties.Reversal settings;

    public ReversalRetryJob(TransactionJournal journal, SwitchProperties properties) {
        this.journal = journal;
        this.settings = properties.reversal();
    }

    @Scheduled(fixedDelayString = "${cartati.switch.reversal.check-every:PT30S}",
            initialDelayString = "${cartati.switch.reversal.check-every:PT30S}")
    public void retry() {
        try {
            int retried = journal.retryUnacknowledgedReversals(settings.retryAfter(), settings.batchSize());
            if (retried > 0) {
                log.warn("{} reversal(s) sans accusé de l'émetteur republié(s)", retried);
            }
        } catch (RuntimeException e) {
            log.warn("Relance des reversals interrompue : {}", e.getMessage());
        }
    }
}
