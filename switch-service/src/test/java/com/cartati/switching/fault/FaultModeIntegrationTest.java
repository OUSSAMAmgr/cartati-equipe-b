package com.cartati.switching.fault;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.support.Outbox;
import com.cartati.switching.support.SwitchFixtures;
import com.cartati.switching.support.TestJwt;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/** Mode panne (CFL-35) : chaque panne produit, via le vrai code de résilience, le comportement documenté. */
class FaultModeIntegrationTest extends IssuerStubIntegrationTest {

    private static final RequestPostProcessor TESTER = TestJwt.user("RESILIENCE_TESTER");

    @Autowired
    private FaultModeRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void lift() {
        faultModes.clear("test");
    }

    private ResultActions setFault(RequestPostProcessor who, String body) throws Exception {
        return mvc.perform(post("/api/switch/admin/fault-mode").with(who)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void fault(String body) throws Exception {
        setFault(TESTER, body).andExpect(status().isOk());
    }

    private static int issuerCalls() {
        return ISSUER.findAll(postRequestedFor(urlEqualTo("/api/issuer/authorizations"))).size();
    }

    @Test
    void only_a_resilience_tester_injects_a_fault_an_admin_only_reads_them() throws Exception {
        String body = "{\"issuerId\":\"BANK_C\",\"mode\":\"BANK_DOWN\"}";
        for (String role : new String[] {"ADMIN", "MERCHANT", "SERVICE"}) {
            setFault(TestJwt.user(role), body)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"));
        }
        mvc.perform(post("/api/switch/admin/fault-mode").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/switch/admin/fault-mode").with(TestJwt.user("ADMIN")))
                .andExpect(status().isForbidden());
        assertThat(repository.count()).isZero();

        setFault(TESTER, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuerId").value("BANK_C"))
                .andExpect(jsonPath("$.mode").value("BANK_DOWN"))
                .andExpect(jsonPath("$.activatedBy").isNotEmpty());
        mvc.perform(get("/api/switch/admin/fault-mode").with(TestJwt.user("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].issuerId").value("BANK_C"))
                .andExpect(jsonPath("$[0].mode").value("BANK_DOWN"));
    }

    @Test
    void an_unknown_issuer_or_a_slow_bank_without_delay_is_rejected() throws Exception {
        setFault(TESTER, "{\"issuerId\":\"BANK_Z\",\"mode\":\"BANK_DOWN\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MODE_PANNE_INVALIDE"));
        setFault(TESTER, "{\"issuerId\":\"BANK_C\",\"mode\":\"SLOW_BANK\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MODE_PANNE_INVALIDE"));
        setFault(TESTER, "{\"issuerId\":\"BANK_C\",\"mode\":\"SLOW_BANK\",\"delayMs\":60001}")
                .andExpect(status().isBadRequest());
        setFault(TESTER, "{\"issuerId\":\"BANK_C\",\"mode\":\"ON_FIRE\"}")
                .andExpect(status().isBadRequest());
        assertThat(repository.count()).isZero();
    }

    @Test
    void slow_bank_within_the_budget_only_delays_the_decision() throws Exception {
        fault("{\"issuerId\":\"BANK_C\",\"mode\":\"SLOW_BANK\",\"delayMs\":800}");
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));

        long start = System.nanoTime();
        authorize(SwitchFixtures.request(id, 1250))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(800));
    }

    @Test
    void slow_bank_beyond_5_seconds_times_out_pending_with_a_reversal_and_nothing_reached_the_issuer()
            throws Exception {
        fault("{\"issuerId\":\"BANK_C\",\"mode\":\"SLOW_BANK\",\"delayMs\":7000}");
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));

        long start = System.nanoTime();
        authorize(SwitchFixtures.request(id, 1250))
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.pendingReason").value("ISSUER_TIMEOUT"))
                .andExpect(jsonPath("$.authorizationCode").doesNotExist());
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(6500));
        assertThat(Outbox.of(jdbc, id, "payment.reversal")).hasSize(1);
        // L'attente a été coupée par le TimeLimiter : la demande n'est jamais partie
        Thread.sleep(2500);
        assertThat(issuerCalls()).isZero();
    }

    @Test
    void bank_down_refuses_without_calling_the_issuer_and_opens_the_circuit() throws Exception {
        fault("{\"issuerId\":\"BANK_C\",\"mode\":\"BANK_DOWN\"}");
        // Fenêtre de test : 4 appels, 50 % d'échecs → ouverture
        for (int i = 0; i < 4; i++) {
            authorize(SwitchFixtures.request(UUID.randomUUID(), 1250))
                    .andExpect(jsonPath("$.status").value("REFUSEE"))
                    .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));
        }
        assertThat(circuitBreakers.circuitBreaker("BANK_C").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(issuerCalls()).isZero();
        // Les autres émetteurs ne sont pas touchés
        assertThat(circuitBreakers.circuitBreaker("BANK_DOWN").getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        // La console voit le circuit ouvert et la panne qui l'a provoqué
        authorize(SwitchFixtures.request(UUID.randomUUID(), 1250))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));
        mvc.perform(get("/api/switch/admin/circuits").with(TestJwt.user("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.issuerId == 'BANK_C')].state").value("OPEN"))
                .andExpect(jsonPath("$[?(@.issuerId == 'BANK_C')].faultMode.mode").value("BANK_DOWN"))
                .andExpect(jsonPath("$[?(@.issuerId == 'BANK_C')].notPermittedCalls").value(org.hamcrest.Matchers
                        .contains(org.hamcrest.Matchers.greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$[?(@.issuerId == 'BANK_DOWN')].state").value("CLOSED"))
                .andExpect(jsonPath("$[?(@.issuerId == 'BANK_DOWN')].faultMode").isEmpty());
    }

    @Test
    void circuits_are_read_by_resilience_tester_and_admin_only() throws Exception {
        mvc.perform(get("/api/switch/admin/circuits").with(TESTER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].bulkheadMax").isNumber());
        mvc.perform(get("/api/switch/admin/circuits").with(TestJwt.acquirer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/switch/admin/circuits").with(TestJwt.user("MERCHANT"))).andExpect(status().isForbidden());
    }

    @Test
    void lost_response_reaches_the_issuer_but_stays_pending_with_a_reversal() throws Exception {
        fault("{\"issuerId\":\"BANK_C\",\"mode\":\"LOST_RESPONSE\"}");
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));

        authorize(SwitchFixtures.request(id, 1250))
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.pendingReason").value("ISSUER_TIMEOUT"))
                .andExpect(jsonPath("$.authorizationCode").doesNotExist());

        assertThat(issuerCalls()).isEqualTo(1);
        assertThat(Outbox.of(jdbc, id, "payment.reversal")).hasSize(1);
        mvc.perform(get("/api/switch/transactions/{id}", id).with(TestJwt.acquirer()))
                .andExpect(jsonPath("$.reversalStatus").value("PENDING"));
    }

    @Test
    void duplicate_message_sends_the_same_request_twice_and_keeps_one_decision() throws Exception {
        fault("{\"issuerId\":\"BANK_C\",\"mode\":\"DUPLICATE_MESSAGE\"}");
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));

        authorize(SwitchFixtures.request(id, 1250))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.authorizationCode").value("A1B2C3"));

        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(issuerCalls()).isEqualTo(2));
        // Les deux messages portent la même clé d'idempotence : l'émetteur ne débite qu'une fois
        assertThat(ISSUER.findAll(postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withHeader("Idempotency-Key", equalTo(id.toString()))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(id.toString()))))).hasSize(2);
    }

    @Test
    void none_lifts_the_fault_and_all_targets_every_issuer() throws Exception {
        fault("{\"issuerId\":\"ALL\",\"mode\":\"LOST_RESPONSE\"}");
        assertThat(repository.findAll()).extracting(FaultMode::getIssuerId).containsExactlyInAnyOrder("BANK_C", "BANK_DOWN");

        fault("{\"issuerId\":\"BANK_C\",\"mode\":\"NONE\"}");
        assertThat(repository.findAll()).extracting(FaultMode::getIssuerId).containsExactly("BANK_DOWN");
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));
        authorize(SwitchFixtures.request(id, 1250)).andExpect(jsonPath("$.status").value("AUTORISEE"));

        mvc.perform(delete("/api/switch/admin/fault-mode").with(TESTER)).andExpect(status().isNoContent());
        mvc.perform(get("/api/switch/admin/fault-mode").with(TESTER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void a_fault_with_a_duration_lifts_itself() throws Exception {
        setFault(TESTER, "{\"issuerId\":\"BANK_C\",\"mode\":\"BANK_DOWN\",\"durationSeconds\":1}")
                .andExpect(jsonPath("$.expiresAt").isNotEmpty());
        UUID during = UUID.randomUUID();
        issuerAnswers(during, authorized(during));
        authorize(SwitchFixtures.request(during, 1250))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));

        Thread.sleep(1200);
        mvc.perform(get("/api/switch/admin/fault-mode").with(TESTER)).andExpect(jsonPath("$.length()").value(0));
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));
        authorize(SwitchFixtures.request(id, 1250)).andExpect(jsonPath("$.status").value("AUTORISEE"));
    }

    @Test
    void a_fault_written_by_another_replica_is_applied_within_the_refresh_delay() throws Exception {
        // Une autre réplique écrit la panne en base : la copie locale la voit au plus 1 s plus tard
        repository.saveAndFlush(FaultMode.create("BANK_C", FaultType.BANK_DOWN, null, Instant.now(), null, "autre"));

        // L'émetteur simulé autorise chaque demande : un refus prouve que la panne est appliquée
        await().atMost(Duration.ofSeconds(3)).pollInterval(Duration.ofMillis(200)).untilAsserted(() -> {
            UUID id = UUID.randomUUID();
            issuerAnswers(id, authorized(id));
            authorize(SwitchFixtures.request(id, 1250))
                    .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));
        });
    }
}
