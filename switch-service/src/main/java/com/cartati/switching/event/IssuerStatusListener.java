package com.cartati.switching.event;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.cartati.commons.kafka.CartatiTopics;
import com.cartati.commons.kafka.InvalidEventException;
import com.cartati.commons.web.TransactionContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Consommateur de {@code payment.status} : seuls les accusés de reversal de l'émetteur ({@code source: ISSUER})
 * concernent le switch ; ses propres événements ({@code source: SWITCH}) sont ignorés.
 */
@Component
public class IssuerStatusListener {

    private final IssuerStatusHandler handler;
    private final ObjectMapper json;

    public IssuerStatusListener(IssuerStatusHandler handler, ObjectMapper json) {
        this.handler = handler;
        this.json = json;
    }

    @KafkaListener(topics = CartatiTopics.PAYMENT_STATUS)
    public void onStatus(ConsumerRecord<String, String> record) {
        PaymentStatusChanged event;
        try {
            event = json.readValue(record.value(), PaymentStatusChanged.class);
        } catch (JsonProcessingException e) {
            throw new InvalidEventException("Statut illisible", e);
        }
        if (event == null || event.eventId() == null || event.transactionId() == null || event.source() == null
                || event.status() == null) {
            throw new InvalidEventException("Statut incomplet (champs obligatoires du contrat absents)");
        }
        if (event.source() != EventSource.ISSUER || event.reversalResult() == null) {
            return;
        }
        try (TransactionContext.Scope ignored = TransactionContext.open(event.transactionId())) {
            handler.handle(event);
        }
    }
}
