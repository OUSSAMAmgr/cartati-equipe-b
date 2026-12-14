package com.cartati.switching.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.commons.kafka.ProcessedEvents;
import com.cartati.switching.service.TransactionJournal;

/**
 * Accusé d'un reversal par l'émetteur : idempotent par {@code eventId} ; l'inscription de l'eventId, la mise à
 * jour du journal et l'événement pour l'acquéreur sont dans UNE transaction.
 */
@Service
public class IssuerStatusHandler {

    static final String CONSUMER = "switch-service.issuer-status";

    private static final Logger log = LoggerFactory.getLogger(IssuerStatusHandler.class);

    private final ProcessedEvents processedEvents;
    private final TransactionJournal journal;

    public IssuerStatusHandler(ProcessedEvents processedEvents, TransactionJournal journal) {
        this.processedEvents = processedEvents;
        this.journal = journal;
    }

    @Transactional
    public void handle(PaymentStatusChanged event) {
        if (!processedEvents.firstDelivery(event.eventId(), CONSUMER)) {
            return;
        }
        journal.acknowledgeReversal(event.transactionId(), event.status(), event.refusalCode()).ifPresentOrElse(
                tx -> log.info("Reversal acquitté par {} ({}) : journal {}", tx.getIssuerId(), event.reversalResult(),
                        tx.getStatus()),
                () -> log.warn("Accusé de reversal pour une transaction absente du journal : ignoré"));
    }
}
