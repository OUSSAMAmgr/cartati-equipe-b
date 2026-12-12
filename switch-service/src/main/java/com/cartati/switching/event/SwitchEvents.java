package com.cartati.switching.event;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.commons.kafka.CartatiTopics;
import com.cartati.commons.kafka.OutboxWriter;
import com.cartati.switching.domain.SwitchTransaction;

/**
 * Événements du switch, écrits dans l'outbox DANS la transaction qui modifie le journal : le changement d'état
 * et son événement sont validés ensemble, même si Kafka est arrêté à ce moment-là.
 */
@Component
public class SwitchEvents {

    private final OutboxWriter outbox;

    public SwitchEvents(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    /** Nouveau statut de l'entrée (décision, timeout, refus, annulation) pour l'acquéreur. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void statusChanged(SwitchTransaction tx) {
        outbox.enqueue(CartatiTopics.PAYMENT_STATUS, PaymentStatusChanged.of(tx));
    }

    /** Reversal à envoyer à l'émetteur (premier envoi au timeout, puis relances faute d'accusé). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reversalRequested(SwitchTransaction tx) {
        outbox.enqueue(CartatiTopics.PAYMENT_REVERSAL, PaymentReversalRequested.of(tx));
    }
}
