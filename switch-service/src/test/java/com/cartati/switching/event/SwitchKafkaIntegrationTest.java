package com.cartati.switching.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.cartati.commons.kafka.CartatiTopics;
import com.cartati.commons.kafka.KafkaHeaders;
import com.cartati.switching.KafkaIntegrationTest;
import com.cartati.switching.support.Outbox;
import com.cartati.switching.support.SwitchFixtures;

/** Relais de l'outbox du switch vers un vrai Kafka. */
class SwitchKafkaIntegrationTest extends KafkaIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void the_status_event_is_relayed_to_kafka_keyed_by_transaction_id() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));
        authorize(SwitchFixtures.request(id, 1250)).andExpect(status().isOk());

        List<ConsumerRecord<String, String>> records = records(CartatiTopics.PAYMENT_STATUS, id, 1, Duration.ofSeconds(20));
        assertThat(records).hasSize(1);
        ConsumerRecord<String, String> record = records.get(0);
        assertThat(KafkaHeaders.transactionId(record)).contains(id);
        assertThat(KafkaHeaders.value(record, KafkaHeaders.EVENT_TYPE)).contains(PaymentStatusChanged.TYPE);
        assertThat(record.value()).contains("\"status\":\"AUTORISEE\"");
        await().atMost(Duration.ofSeconds(10))
                .until(() -> Outbox.of(jdbc, id).stream().allMatch(Outbox.Row::published));
    }
}
