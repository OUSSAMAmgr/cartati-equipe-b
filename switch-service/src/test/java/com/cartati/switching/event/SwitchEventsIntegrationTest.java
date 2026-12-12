package com.cartati.switching.event;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.cartati.commons.kafka.CartatiTopics;
import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.domain.Channel;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.support.Contracts;
import com.cartati.switching.support.Outbox;
import com.cartati.switching.support.SwitchFixtures;
import com.fasterxml.jackson.databind.JsonNode;

/** Chaque changement du journal écrit son événement payment.status dans l'outbox (relais désactivé ici). */
class SwitchEventsIntegrationTest extends IssuerStubIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    private JsonNode onlyStatusEvent(UUID id) throws Exception {
        List<Outbox.Row> rows = Outbox.of(jdbc, id, CartatiTopics.PAYMENT_STATUS);
        assertThat(rows).hasSize(1);
        Outbox.Row row = rows.get(0);
        assertThat(row.key()).isEqualTo(id.toString());
        assertThat(row.eventType()).isEqualTo(PaymentStatusChanged.TYPE);
        Contracts.assertValidEvent(CartatiTopics.PAYMENT_STATUS, row.payload());
        return json.readTree(row.payload());
    }

    @Test
    void an_issuer_decision_publishes_the_new_status_for_the_acquirer() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));
        authorize(SwitchFixtures.request(id, 1250)).andExpect(status().isOk());

        JsonNode event = onlyStatusEvent(id);
        assertThat(event.get("source").asText()).isEqualTo("SWITCH");
        assertThat(event.get("status").asText()).isEqualTo("AUTORISEE");
        assertThat(event.get("authorizationCode").asText()).isEqualTo("A1B2C3");
        assertThat(event.get("reversalStatus").asText()).isEqualTo("NONE");
        assertThat(event.get("amount").asLong()).isEqualTo(1250);
        assertThat(event.get("transactionId").asText()).isEqualTo(id.toString());
        // Jamais de PAN, même masqué, dans les événements
        assertThat(event.toString()).doesNotContain("453210");
    }

    @Test
    void an_unreachable_issuer_publishes_the_refusal() throws Exception {
        UUID id = UUID.randomUUID();
        authorize(SwitchFixtures.request(id, 1250, BANK_DOWN_PAN, Channel.POS))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));

        JsonNode event = onlyStatusEvent(id);
        assertThat(event.get("status").asText()).isEqualTo("REFUSEE");
        assertThat(event.get("refusalCode").asText()).isEqualTo("BANQUE_INDISPONIBLE");
    }

    @Test
    void an_otp_challenge_publishes_the_pending_status() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, decision(id, "\"status\":\"EN_ATTENTE\",\"pendingReason\":\"OTP_REQUIRED\","
                + "\"otpExpiresAt\":\"2026-12-12T10:05:00Z\",\"otpAttemptsLeft\":3"));
        authorize(SwitchFixtures.request(id, 1250, SwitchFixtures.BANK_C_PAN, Channel.ECOMMERCE))
                .andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"));

        JsonNode event = onlyStatusEvent(id);
        assertThat(event.get("status").asText()).isEqualTo("EN_ATTENTE");
        assertThat(event.get("pendingReason").asText()).isEqualTo("OTP_REQUIRED");
    }

    @Test
    void a_replayed_duplicate_publishes_nothing_more() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));
        AuthorizationRequest request = SwitchFixtures.request(id, 1250);
        authorize(request).andExpect(status().isOk());
        authorize(request).andExpect(status().isOk());

        assertThat(Outbox.of(jdbc, id, CartatiTopics.PAYMENT_STATUS)).hasSize(1);
    }

    @Test
    void an_unknown_bin_is_neither_journaled_nor_published() throws Exception {
        UUID id = UUID.randomUUID();
        authorize(SwitchFixtures.request(id, 1250, SwitchFixtures.UNKNOWN_BIN_PAN, Channel.POS))
                .andExpect(status().isUnprocessableEntity());
        assertThat(Outbox.of(jdbc, id)).isEmpty();
    }

    @Test
    void a_refusal_from_the_issuer_is_published_with_its_code() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"transactionId\":\"" + id + "\",\"status\":\"REFUSEE\",\"refusalCode\":\"CARTE_BLOQUEE\","
                        + "\"amount\":1250,\"maskedPan\":\"453210******0010\",\"respondedAt\":\"2026-12-12T10:00:01Z\"}"));
        authorize(SwitchFixtures.request(id, 1250)).andExpect(jsonPath("$.status").value("REFUSEE"));

        assertThat(onlyStatusEvent(id).get("refusalCode").asText()).isEqualTo("CARTE_BLOQUEE");
    }
}
