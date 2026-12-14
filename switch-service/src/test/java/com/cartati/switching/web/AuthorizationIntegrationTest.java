package com.cartati.switching.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;

import com.cartati.switching.IssuerStubIntegrationTest;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.cartati.switching.domain.Channel;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.support.SwitchFixtures;
import com.cartati.switching.support.TestJwt;

@ExtendWith(OutputCaptureExtension.class)
class AuthorizationIntegrationTest extends IssuerStubIntegrationTest {

    @Test
    void an_authorization_is_forwarded_unchanged_to_the_issuer_and_journaled(CapturedOutput output) throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));

        authorize(SwitchFixtures.request(id, 1250))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Transaction-Id", id.toString()))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.authorizationCode").value("A1B2C3"))
                .andExpect(jsonPath("$.issuerId").value("BANK_C"))
                .andExpect(jsonPath("$.maskedPan").value("453210******0010"))
                .andExpect(jsonPath("$.refusalCode").doesNotExist());

        // Même transactionId de A jusqu'à C : en-têtes et corps ; PAN et CVV transmis à l'émetteur seulement
        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withHeader("X-Transaction-Id", equalTo(id.toString()))
                .withHeader("Idempotency-Key", equalTo(id.toString()))
                .withRequestBody(containing("\"pan\":\"" + SwitchFixtures.BANK_C_PAN + "\""))
                .withRequestBody(containing("\"tokenized\":false")));
        mvc.perform(get("/api/switch/transactions/{id}", id).with(TestJwt.user("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.reversalStatus").value("NONE"))
                .andExpect(jsonPath("$.issuerLatencyMs").isNumber());
        assertThat(output.getAll()).doesNotContain(SwitchFixtures.BANK_C_PAN).contains(id.toString());
    }

    @Test
    void a_duplicate_request_replays_the_stored_answer_without_calling_the_issuer_again() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));
        AuthorizationRequest request = SwitchFixtures.request(id, 1250);

        String first = authorize(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = authorize(request).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
    }

    @Test
    void the_same_transaction_id_with_another_amount_is_a_409() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));
        authorize(SwitchFixtures.request(id, 1250)).andExpect(status().isOk());
        authorize(SwitchFixtures.request(id, 5000))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void an_issuer_refusal_is_a_200_refusee_with_its_code() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, decision(id, "\"status\":\"REFUSEE\",\"refusalCode\":\"SOLDE_INSUFFISANT\""));
        authorize(SwitchFixtures.request(id, 1250))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("SOLDE_INSUFFISANT"));
    }

    @Test
    void an_unknown_card_of_a_known_bin_is_refused_as_suspected_fraud() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, aResponse().withStatus(404).withHeader("Content-Type", "application/problem+json")
                .withBody("{\"status\":404,\"code\":\"CARTE_INCONNUE\"}"));
        authorize(SwitchFixtures.request(id, 1250))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"));
    }

    @Test
    void the_otp_flow_is_relayed_to_the_issuer_and_a_second_submission_is_not() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, decision(id, "\"status\":\"EN_ATTENTE\",\"pendingReason\":\"OTP_REQUIRED\","
                + "\"otpExpiresAt\":\"2026-12-12T10:05:00Z\",\"otpAttemptsLeft\":3"));
        authorize(SwitchFixtures.request(id, 1250, SwitchFixtures.BANK_C_PAN, Channel.ECOMMERCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"))
                .andExpect(jsonPath("$.otpAttemptsLeft").value(3));

        ISSUER.stubFor(WireMock.post(urlEqualTo("/api/issuer/otp/verify"))
                .willReturn(decision(id, "\"status\":\"AUTORISEE\",\"authorizationCode\":\"OTP0K1\"")));
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/switch/authorizations/{id}/otp", id).with(TestJwt.acquirer())
                            .header("X-Transaction-Id", id.toString())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"otp\":\"123456\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("AUTORISEE"))
                    .andExpect(jsonPath("$.authorizationCode").value("OTP0K1"));
        }
        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/otp/verify"))
                .withHeader("X-Transaction-Id", equalTo(id.toString()))
                .withRequestBody(containing("\"otp\":\"123456\"")));
    }

    @Test
    void an_otp_for_a_transaction_that_does_not_wait_for_one_is_a_409() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, aResponse().withFixedDelay(7000).withBody("{}"));
        authorize(SwitchFixtures.request(id, 1250)).andExpect(jsonPath("$.pendingReason").value("ISSUER_TIMEOUT"));
        mvc.perform(post("/api/switch/authorizations/{id}/otp", id).with(TestJwt.acquirer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"otp\":\"123456\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OTP_NON_ATTENDU"));
    }

    @Test
    void an_unknown_bin_is_a_422_and_a_decimal_amount_a_400() throws Exception {
        authorize(SwitchFixtures.request(UUID.randomUUID(), 1250, SwitchFixtures.UNKNOWN_BIN_PAN, Channel.POS))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BIN_INCONNU"));

        String body = json.writeValueAsString(SwitchFixtures.request(UUID.randomUUID(), 1250))
                .replace("\"amount\":1250", "\"amount\":12.5");
        mvc.perform(post("/api/switch/authorizations").with(TestJwt.acquirer())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void a_header_that_differs_from_the_body_transaction_id_is_a_400() throws Exception {
        AuthorizationRequest request = SwitchFixtures.request(UUID.randomUUID(), 1250);
        mvc.perform(post("/api/switch/authorizations").with(TestJwt.acquirer())
                        .header("X-Transaction-Id", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        ISSUER.verify(0, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
    }

    @Test
    void only_a_service_may_authorize_and_the_console_may_read_the_journal() throws Exception {
        AuthorizationRequest request = SwitchFixtures.request(UUID.randomUUID(), 1250);
        mvc.perform(post("/api/switch/authorizations").with(TestJwt.user("MERCHANT"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/switch/transactions/{id}", UUID.randomUUID()).with(TestJwt.user("CLIENT")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/switch/transactions/{id}", UUID.randomUUID()).with(TestJwt.user("RESILIENCE_TESTER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_INCONNUE"));
    }
}
