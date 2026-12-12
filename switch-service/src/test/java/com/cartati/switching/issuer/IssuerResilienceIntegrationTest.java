package com.cartati.switching.issuer;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.cartati.switching.IssuerStubIntegrationTest;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.cartati.switching.domain.Channel;
import com.cartati.switching.domain.PendingReason;
import com.cartati.switching.domain.ReversalStatus;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.service.TransactionJournal;
import com.cartati.switching.support.SwitchFixtures;
import com.cartati.switching.support.TestJwt;
import com.cartati.commons.transaction.TransactionStatus;
import com.fasterxml.jackson.databind.JsonNode;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/** Critères d'acceptation du lot L07 : émetteur lent → ≤ 5 s + EN_ATTENTE ; émetteur en panne → circuit ouvert. */
class IssuerResilienceIntegrationTest extends IssuerStubIntegrationTest {

    @Autowired
    private TransactionJournal journal;

    @Autowired
    private ResilientIssuerGateway gateway;

    @Test
    void a_slow_issuer_gets_an_answer_within_5_seconds_pending_never_authorized() throws Exception {
        UUID id = UUID.randomUUID();
        // Le stub finit par autoriser, mais trop tard (7 s) : cette réponse ne doit jamais être utilisée
        issuerAnswers(id, authorized(id).withFixedDelay(7000));

        long start = System.nanoTime();
        authorize(SwitchFixtures.request(id, 1250))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.pendingReason").value("ISSUER_TIMEOUT"))
                .andExpect(jsonPath("$.authorizationCode").doesNotExist());
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        // Coupé par le TimeLimiter (5 s), bien avant la réponse tardive (7 s) ; la marge absorbe une machine de
        // CI chargée (journalisation après la coupure) sans rien perdre de la preuve.
        assertThat(elapsed).isGreaterThanOrEqualTo(Duration.ofMillis(4900)).isLessThan(Duration.ofMillis(6500));
        SwitchTransaction tx = journal.get(id);
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(tx.getPendingReason()).isEqualTo(PendingReason.ISSUER_TIMEOUT);
        assertThat(tx.getReversalStatus()).isEqualTo(ReversalStatus.PENDING);
        // L'acquéreur interroge le journal : toujours EN_ATTENTE, reversal en cours
        mvc.perform(get("/api/switch/transactions/{id}", id).with(TestJwt.acquirer()))
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.reversalStatus").value("PENDING"));
    }

    @Test
    void a_failing_issuer_opens_the_circuit_then_answers_immediately_without_calling_it() throws Exception {
        ISSUER.stubFor(WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse().withStatus(503)));
        // Fenêtre de test : 4 appels, 50 % d'échecs → ouverture
        for (int i = 0; i < 4; i++) {
            authorize(SwitchFixtures.request(UUID.randomUUID(), 1250))
                    .andExpect(jsonPath("$.status").value("REFUSEE"))
                    .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));
        }
        assertThat(gateway.circuitState("BANK_C")).isEqualTo(CircuitBreaker.State.OPEN);

        long start = System.nanoTime();
        authorize(SwitchFixtures.request(UUID.randomUUID(), 1250))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(500));
        // Circuit ouvert : le 5e appel n'est jamais parti chez l'émetteur
        ISSUER.verify(4, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
    }

    @Test
    void a_half_open_circuit_closes_again_after_successful_trial_calls() throws Exception {
        CircuitBreaker circuit = circuitBreakers.circuitBreaker("BANK_C");
        circuit.transitionToOpenState();
        circuit.transitionToHalfOpenState();
        for (int i = 0; i < 3; i++) {
            UUID id = UUID.randomUUID();
            issuerAnswers(id, authorized(id));
            authorize(SwitchFixtures.request(id, 1250)).andExpect(jsonPath("$.status").value("AUTORISEE"));
        }
        assertThat(circuit.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void issuer_refusals_4xx_do_not_open_the_circuit() throws Exception {
        ISSUER.stubFor(WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"status\":404,\"code\":\"CARTE_INCONNUE\"}")));
        for (int i = 0; i < 6; i++) {
            authorize(SwitchFixtures.request(UUID.randomUUID(), 1250))
                    .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"));
        }
        assertThat(gateway.circuitState("BANK_C")).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void an_unreachable_issuer_is_refused_with_banque_indisponible() throws Exception {
        authorize(SwitchFixtures.request(UUID.randomUUID(), 1250, BANK_DOWN_PAN, Channel.POS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"))
                .andExpect(jsonPath("$.issuerId").value("BANK_DOWN"));
    }

    @Test
    void an_inconsistent_issuer_answer_is_ambiguous_and_never_authorized() throws Exception {
        UUID id = UUID.randomUUID();
        // AUTORISEE sans code d'autorisation : réponse non conforme au contrat
        issuerAnswers(id, decision(id, "\"status\":\"AUTORISEE\""));
        authorize(SwitchFixtures.request(id, 1250))
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.pendingReason").value("ISSUER_TIMEOUT"));
    }

    @Test
    void the_bulkhead_refuses_at_once_what_exceeds_the_concurrent_calls_of_a_slow_issuer() throws Exception {
        // Bulkhead de test : 2 appels simultanés par émetteur ; l'émetteur met 7 s à répondre
        ISSUER.stubFor(WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse().withStatus(200).withFixedDelay(7000)));
        int calls = 3;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(calls);
        try {
            List<Future<JsonNode>> answers = new ArrayList<>();
            for (int i = 0; i < calls; i++) {
                answers.add(pool.submit(() -> {
                    start.await();
                    String body = authorize(SwitchFixtures.request(UUID.randomUUID(), 1250))
                            .andReturn().getResponse().getContentAsString();
                    return json.readTree(body);
                }));
            }
            start.countDown();
            List<String> outcomes = new ArrayList<>();
            for (Future<JsonNode> answer : answers) {
                JsonNode node = answer.get(30, TimeUnit.SECONDS);
                outcomes.add(node.path("status").asText() + "/"
                        + node.path(node.has("refusalCode") ? "refusalCode" : "pendingReason").asText());
            }
            assertThat(outcomes).containsExactlyInAnyOrder("EN_ATTENTE/ISSUER_TIMEOUT", "EN_ATTENTE/ISSUER_TIMEOUT",
                    "REFUSEE/BANQUE_INDISPONIBLE");
        } finally {
            pool.shutdownNow();
        }
        ISSUER.verify(2, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
    }
}
