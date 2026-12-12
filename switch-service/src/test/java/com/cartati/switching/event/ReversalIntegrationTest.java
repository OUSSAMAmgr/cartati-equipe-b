package com.cartati.switching.event;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.cartati.commons.kafka.CartatiTopics;
import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.domain.ReversalStatus;
import com.cartati.switching.service.TransactionJournal;
import com.cartati.switching.support.Contracts;
import com.cartati.switching.support.Outbox;
import com.cartati.switching.support.SwitchFixtures;
import com.cartati.switching.support.TestJwt;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Timeout vers l'émetteur → reversal publié dans la même transaction ; accusé de l'émetteur → journal ANNULEE ;
 * pas d'accusé → reversal republié. Relais coupé : les messages sont lus dans outbox_events.
 */
class ReversalIntegrationTest extends IssuerStubIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    IssuerStatusHandler issuerStatus;
    @Autowired
    TransactionJournal journal;

    /** Autorisation sans réponse de l'émetteur dans les 5 s. */
    private UUID timedOut() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, aResponse().withFixedDelay(7000).withBody("{}"));
        authorize(SwitchFixtures.request(id, 4_000)).andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.pendingReason").value("ISSUER_TIMEOUT"));
        return id;
    }

    private List<JsonNode> messages(UUID id, String topic) {
        return Outbox.of(jdbc, id, topic).stream().map(row -> {
            Contracts.assertValidEvent(topic, row.payload());
            try {
                return json.readTree(row.payload());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }).toList();
    }

    private static PaymentStatusChanged ack(UUID id, TransactionStatus status, RefusalCode code, ReversalResult result) {
        return new PaymentStatusChanged(UUID.randomUUID(), PaymentStatusChanged.TYPE, id, EventSource.ISSUER, status,
                code, null, null, result, null, "BANK_C", 4_000L, "MAD", Instant.now());
    }

    @Test
    void an_issuer_timeout_publishes_a_reversal_and_never_a_second_debit() throws Exception {
        UUID id = timedOut();

        List<JsonNode> reversals = messages(id, CartatiTopics.PAYMENT_REVERSAL);
        assertThat(reversals).singleElement().satisfies(reversal -> {
            assertThat(reversal.get("reason").asText()).isEqualTo("ISSUER_TIMEOUT");
            assertThat(reversal.get("issuerId").asText()).isEqualTo("BANK_C");
            assertThat(reversal.get("amount").asLong()).isEqualTo(4_000);
            assertThat(reversal.get("attempt").asInt()).isEqualTo(1);
            assertThat(reversal.toString()).doesNotContain(SwitchFixtures.BANK_C_PAN).doesNotContain("cvv");
        });
        assertThat(messages(id, CartatiTopics.PAYMENT_STATUS)).singleElement().satisfies(status -> {
            assertThat(status.get("status").asText()).isEqualTo("EN_ATTENTE");
            assertThat(status.get("reversalStatus").asText()).isEqualTo("PENDING");
        });
        // Le reversal et le statut ont été écrits dans la transaction du timeout, avant la réponse à l'acquéreur
        assertThat(journal.get(id).getReversalStatus()).isEqualTo(ReversalStatus.PENDING);
    }

    @Test
    void the_issuer_acknowledgement_cancels_the_journal_entry_and_informs_the_acquirer() throws Exception {
        UUID id = timedOut();
        PaymentStatusChanged released = ack(id, TransactionStatus.ANNULEE, null, ReversalResult.RELEASED);

        issuerStatus.handle(released);
        issuerStatus.handle(released);

        mvc.perform(get("/api/switch/transactions/{id}", id).with(TestJwt.user("ADMIN")))
                .andExpect(jsonPath("$.status").value("ANNULEE"))
                .andExpect(jsonPath("$.reversalStatus").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.pendingReason").doesNotExist());
        List<JsonNode> statuses = messages(id, CartatiTopics.PAYMENT_STATUS);
        assertThat(statuses).extracting(s -> s.get("status").asText()).containsExactly("EN_ATTENTE", "ANNULEE");
        assertThat(statuses.get(1).get("reversalStatus").asText()).isEqualTo("ACKNOWLEDGED");
        assertThat(statuses.get(1).get("source").asText()).isEqualTo("SWITCH");
    }

    @Test
    void a_refusal_kept_by_the_issuer_is_mirrored_and_a_late_acknowledgement_changes_nothing() throws Exception {
        UUID id = timedOut();
        issuerStatus.handle(ack(id, TransactionStatus.REFUSEE, RefusalCode.SOLDE_INSUFFISANT,
                ReversalResult.NOTHING_TO_RELEASE));
        issuerStatus.handle(ack(id, TransactionStatus.ANNULEE, null, ReversalResult.ALREADY_REVERSED));

        assertThat(journal.get(id).getStatus()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(journal.get(id).getRefusalCode()).isEqualTo(RefusalCode.SOLDE_INSUFFISANT);
        assertThat(messages(id, CartatiTopics.PAYMENT_STATUS)).hasSize(2);
    }

    @Test
    void a_reversal_without_acknowledgement_is_published_again_until_acknowledged() throws Exception {
        UUID id = timedOut();

        journal.retryUnacknowledgedReversals(Duration.ZERO, 500);
        assertThat(messages(id, CartatiTopics.PAYMENT_REVERSAL)).extracting(r -> r.get("attempt").asInt())
                .containsExactly(1, 2);
        assertThat(journal.get(id).getReversalAttempts()).isEqualTo(2);

        issuerStatus.handle(ack(id, TransactionStatus.ANNULEE, null, ReversalResult.RELEASED));
        journal.retryUnacknowledgedReversals(Duration.ZERO, 500);
        assertThat(messages(id, CartatiTopics.PAYMENT_REVERSAL)).hasSize(2);
    }

    @Test
    void an_explicit_decision_publishes_no_reversal() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));
        authorize(SwitchFixtures.request(id, 1250)).andExpect(jsonPath("$.status").value("AUTORISEE"));
        assertThat(Outbox.of(jdbc, id, CartatiTopics.PAYMENT_REVERSAL)).isEmpty();
    }
}
