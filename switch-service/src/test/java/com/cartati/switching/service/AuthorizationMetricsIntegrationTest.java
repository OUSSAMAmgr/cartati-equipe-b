package com.cartati.switching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.support.SwitchFixtures;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/** Compteur des issues d'autorisation (dashboard Grafana « refus par code ») : une issue par transaction. */
class AuthorizationMetricsIntegrationTest extends IssuerStubIntegrationTest {

    @Autowired
    private MeterRegistry meters;

    @Test
    void each_decision_is_counted_once_by_status_and_refusal_code_and_a_replay_is_not() throws Exception {
        double authorizedBefore = count("AUTORISEE", "NONE");
        double refusedBefore = count("REFUSEE", "SOLDE_INSUFFISANT");

        UUID ok = UUID.randomUUID();
        issuerAnswers(ok, authorized(ok));
        AuthorizationRequest okRequest = SwitchFixtures.request(ok, 1250);
        authorize(okRequest).andExpect(jsonPath("$.status").value("AUTORISEE"));
        authorize(okRequest).andExpect(jsonPath("$.status").value("AUTORISEE"));

        UUID ko = UUID.randomUUID();
        issuerAnswers(ko, decision(ko, "\"status\":\"REFUSEE\",\"refusalCode\":\"SOLDE_INSUFFISANT\""));
        authorize(SwitchFixtures.request(ko, 1250)).andExpect(jsonPath("$.refusalCode").value("SOLDE_INSUFFISANT"));

        assertThat(count("AUTORISEE", "NONE") - authorizedBefore).isEqualTo(1);
        assertThat(count("REFUSEE", "SOLDE_INSUFFISANT") - refusedBefore).isEqualTo(1);
    }

    private double count(String status, String refusalCode) {
        return meters.find(AuthorizationMetrics.NAME)
                .tags("issuer", "BANK_C", "step", "REQUEST", "status", status, "refusal_code", refusalCode)
                .counters().stream().mapToDouble(Counter::count).sum();
    }
}
