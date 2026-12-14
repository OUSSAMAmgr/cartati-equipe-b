package com.cartati.switching.event;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;

import com.cartati.commons.kafka.CartatiTopics;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.KafkaIntegrationTest;
import com.cartati.switching.domain.ReversalStatus;
import com.cartati.switching.service.TransactionJournal;
import com.cartati.switching.support.SwitchFixtures;

/** Boucle complète sur un vrai Kafka : timeout → payment.reversal → accusé de l'émetteur → journal ANNULEE. */
class ReversalKafkaIntegrationTest extends KafkaIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafka;
    @Autowired
    TransactionJournal journal;

    @Test
    void a_timeout_ends_cancelled_once_the_issuer_acknowledges_the_reversal() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, aResponse().withFixedDelay(7000).withBody("{}"));
        authorize(SwitchFixtures.request(id, 4_000)).andExpect(jsonPath("$.pendingReason").value("ISSUER_TIMEOUT"));

        List<ConsumerRecord<String, String>> reversals = records(CartatiTopics.PAYMENT_REVERSAL, id, 1,
                Duration.ofSeconds(20));
        assertThat(reversals).singleElement()
                .satisfies(r -> assertThat(r.value()).contains("\"eventType\":\"PaymentReversalRequested\""));

        PaymentStatusChanged ack = new PaymentStatusChanged(UUID.randomUUID(), PaymentStatusChanged.TYPE, id,
                EventSource.ISSUER, TransactionStatus.ANNULEE, null, null, null, ReversalResult.RELEASED, null,
                "BANK_C", 4_000L, "MAD", Instant.now());
        kafka.send(CartatiTopics.PAYMENT_STATUS, id.toString(), json.writeValueAsString(ack)).get();

        await().atMost(Duration.ofSeconds(30)).until(() -> journal.get(id).getStatus() == TransactionStatus.ANNULEE);
        assertThat(journal.get(id).getReversalStatus()).isEqualTo(ReversalStatus.ACKNOWLEDGED);
        // L'acquéreur reçoit l'état final (le statut EN_ATTENTE, l'accusé de C, puis ANNULEE du switch)
        List<ConsumerRecord<String, String>> statuses = records(CartatiTopics.PAYMENT_STATUS, id, 3,
                Duration.ofSeconds(20));
        assertThat(statuses).anySatisfy(s -> assertThat(s.value())
                .contains("\"source\":\"SWITCH\"").contains("\"status\":\"ANNULEE\""));
    }
}
