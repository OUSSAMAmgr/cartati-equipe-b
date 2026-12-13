package com.cartati.switching.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.cartati.commons.kafka.CartatiTopics;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.fault.FaultModeRequest;
import com.cartati.switching.fault.FaultType;
import com.cartati.switching.repository.SwitchTransactionRepository;
import com.cartati.switching.support.Outbox;
import com.github.tomakehurst.wiremock.http.Fault;

/** Capture et annulation commerçant relayées à l'émetteur ; journal et événements payment.status. */
class CaptureCancellationIntegrationTest extends IssuerStubIntegrationTest {

    @Autowired
    private SwitchTransactionRepository transactions;
    @Autowired
    private JdbcTemplate jdbc;

    private TransactionStatus journaled(UUID transactionId) {
        return transactions.findById(transactionId).orElseThrow().getStatus();
    }

    private List<String> publishedStatuses(UUID transactionId) {
        return Outbox.of(jdbc, transactionId, CartatiTopics.PAYMENT_STATUS).stream()
                .map(row -> row.payload().replaceAll(".*\"status\":\"([A-Z_]+)\".*", "$1")).toList();
    }

    @Test
    void a_capture_is_relayed_to_the_issuer_and_journaled() throws Exception {
        UUID id = authorizedTransaction();
        issuerCaptures(captured(id, 1000));

        capture(id, 1000)
                .andExpect(status().isOk())
                .andExpect(header().string("X-Transaction-Id", id.toString()))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.amount").value(1250))
                .andExpect(jsonPath("$.capturedAmount").value(1000));

        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/captures"))
                .withHeader("X-Transaction-Id", equalTo(id.toString()))
                .withHeader("Idempotency-Key", equalTo(id.toString()))
                .withRequestBody(equalToJson("{\"transactionId\":\"" + id + "\",\"amount\":1000}")));
        assertThat(journaled(id)).isEqualTo(TransactionStatus.CAPTUREE);
        // Date de l'émetteur, qui fait foi pour la journée de compensation (pas l'heure d'arrivée au switch)
        assertThat(transactions.findById(id).orElseThrow().getCapturedAt())
                .isEqualTo(java.time.Instant.parse("2026-12-12T11:00:00Z"));
        assertThat(publishedStatuses(id)).containsExactly("AUTORISEE", "CAPTUREE");
    }

    @Test
    void the_same_capture_is_replayed_from_the_journal_and_another_amount_is_a_conflict() throws Exception {
        UUID id = authorizedTransaction();
        issuerCaptures(captured(id, 1250));
        capture(id, 1250).andExpect(status().isOk());

        capture(id, 1250).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.capturedAmount").value(1250));
        capture(id, 1000).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/captures")));
    }

    @Test
    void a_capture_is_checked_by_the_switch_before_reaching_the_issuer() throws Exception {
        UUID id = authorizedTransaction();
        capture(id, 1251).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("MONTANT_SUPERIEUR_AUTORISE"));

        UUID refused = UUID.randomUUID();
        issuerAnswers(refused, decision(refused, "\"status\":\"REFUSEE\",\"refusalCode\":\"SOLDE_INSUFFISANT\""));
        authorize(com.cartati.switching.support.SwitchFixtures.request(refused, 1250));
        capture(refused, 1250).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSITION_INTERDITE"));

        capture(UUID.randomUUID(), 100).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_INCONNUE"));
        ISSUER.verify(0, postRequestedFor(urlEqualTo("/api/issuer/captures")));
    }

    @Test
    void an_issuer_refusal_is_relayed_with_its_code_and_the_journal_does_not_change() throws Exception {
        UUID id = authorizedTransaction();
        issuerCaptures(problem(409, "TRANSITION_INTERDITE"));

        capture(id, 1250).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSITION_INTERDITE"));
        assertThat(journaled(id)).isEqualTo(TransactionStatus.AUTORISEE);
    }

    @Test
    void an_unreachable_issuer_is_a_503_and_the_capture_can_be_asked_again() throws Exception {
        UUID id = authorizedTransaction();
        issuerCaptures(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));
        capture(id, 1250).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BANQUE_INDISPONIBLE"));
        assertThat(journaled(id)).isEqualTo(TransactionStatus.AUTORISEE);

        issuerCaptures(captured(id, 1250));
        capture(id, 1250).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CAPTUREE"));
    }

    @Test
    void a_capture_sent_twice_by_the_fault_mode_is_journaled_once() throws Exception {
        UUID id = authorizedTransaction();
        issuerCaptures(captured(id, 1250));
        faultModes.set(new FaultModeRequest("BANK_C", FaultType.DUPLICATE_MESSAGE, null, null), "test");

        capture(id, 1250).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CAPTUREE"));

        ISSUER.verify(2, postRequestedFor(urlEqualTo("/api/issuer/captures")));
        assertThat(publishedStatuses(id)).containsExactly("AUTORISEE", "CAPTUREE");
    }

    @Test
    void a_merchant_cancel_sends_a_reversal_and_cancels_the_journal_entry() throws Exception {
        UUID id = authorizedTransaction();
        issuerReverses(reversed(id, "RELEASED"));

        cancel(id).andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.status").value("ANNULEE"));
        cancel(id).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("ANNULEE"));

        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/reversals"))
                .withHeader("X-Transaction-Id", equalTo(id.toString()))
                .withRequestBody(matchingJsonPath("$.reason", equalTo("MERCHANT_CANCEL")))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("1250"))));
        assertThat(publishedStatuses(id)).containsExactly("AUTORISEE", "ANNULEE");
    }

    @Test
    void a_captured_or_unreachable_transaction_is_not_cancelled() throws Exception {
        UUID captured = authorizedTransaction();
        issuerCaptures(captured(captured, 1250));
        capture(captured, 1250);
        cancel(captured).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRANSITION_INTERDITE"));

        UUID unreachable = authorizedTransaction();
        faultModes.set(new FaultModeRequest("BANK_C", FaultType.BANK_DOWN, null, null), "test");
        cancel(unreachable).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BANQUE_INDISPONIBLE"));
        assertThat(journaled(unreachable)).isEqualTo(TransactionStatus.AUTORISEE);
        ISSUER.verify(0, postRequestedFor(urlEqualTo("/api/issuer/reversals")));
    }

    @Test
    void the_issuer_refusing_the_cancel_is_relayed() throws Exception {
        UUID id = authorizedTransaction();
        issuerReverses(problem(409, "TRANSITION_INTERDITE"));
        cancel(id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRANSITION_INTERDITE"));
        assertThat(journaled(id)).isEqualTo(TransactionStatus.AUTORISEE);
    }
}
