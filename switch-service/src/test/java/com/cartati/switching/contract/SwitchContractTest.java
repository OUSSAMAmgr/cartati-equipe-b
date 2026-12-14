package com.cartati.switching.contract;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.domain.Channel;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.support.Contracts;
import com.cartati.switching.support.SwitchFixtures;
import com.cartati.switching.support.TestJwt;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

/**
 * Tests de contrat du switch, dans les deux sens :
 * <ul>
 *   <li>fournisseur : requêtes et réponses de l'API validées contre {@code switch.yaml} (ce que l'acquéreur
 *       et la console attendent) ;</li>
 *   <li>consommateur : chaque requête réellement envoyée à l'émetteur (simulé par WireMock) est validée contre
 *       {@code issuer.yaml}.</li>
 * </ul>
 */
class SwitchContractTest extends IssuerStubIntegrationTest {

    private static final OpenApiInteractionValidator SWITCH_SPEC = Contracts.validator("switch.yaml");
    private static final OpenApiInteractionValidator ISSUER_SPEC = Contracts.validator("issuer.yaml");
    private static final OpenApiInteractionValidator TOKEN_SPEC = Contracts.validator("token.yaml");

    @AfterEach
    void requests_sent_to_the_issuer_follow_its_contract() {
        for (ServeEvent event : ISSUER.getAllServeEvents()) {
            Contracts.assertValid("requête du switch vers l'émetteur " + event.getRequest().getUrl(),
                    ISSUER_SPEC.validateRequest(Contracts.toRequest(event.getRequest())));
        }
        for (ServeEvent event : TOKENS.getAllServeEvents()) {
            Contracts.assertValid("requête du switch vers le token-service " + event.getRequest().getUrl(),
                    TOKEN_SPEC.validateRequest(Contracts.toRequest(event.getRequest())));
        }
    }

    @Test
    void wallet_payments_follow_the_contracts() throws Exception {
        UUID tx = UUID.randomUUID();
        // Réponses du token-service simulé, elles-mêmes validées contre token.yaml
        String detokenized = "{\"transactionId\":\"" + tx + "\",\"cardId\":\"" + UUID.randomUUID()
                + "\",\"card\":{\"pan\":\"" + SwitchFixtures.BANK_C_PAN + "\",\"expiryMonth\":12,\"expiryYear\":2030}}";
        TOKENS.stubFor(WireMock.post(urlEqualTo("/api/token/detokenize"))
                .withRequestBody(WireMock.matchingJsonPath("$.transactionId", WireMock.equalTo(tx.toString())))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(detokenized)));
        issuerAnswers(tx, authorized(tx));
        String cryptogram = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-abcd";
        authorize(SwitchFixtures.walletRequest(tx, 1250, cryptogram, 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(openApi().isValid(SWITCH_SPEC));

        UUID replayed = UUID.randomUUID();
        TOKENS.stubFor(WireMock.post(urlEqualTo("/api/token/detokenize"))
                .withRequestBody(WireMock.matchingJsonPath("$.transactionId", WireMock.equalTo(replayed.toString())))
                .willReturn(aResponse().withStatus(422).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"status\":422,\"code\":\"CRYPTOGRAMME_REJOUE\"}")));
        authorize(SwitchFixtures.walletRequest(replayed, 1250, cryptogram, 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"))
                .andExpect(openApi().isValid(SWITCH_SPEC));

        for (ServeEvent event : TOKENS.getAllServeEvents()) {
            Contracts.assertValid("réponse simulée du token-service",
                    TOKEN_SPEC.validateResponse("/api/token/detokenize", com.atlassian.oai.validator.model.Request.Method.POST,
                            Contracts.toResponse(event.getResponse())));
        }
    }

    /** Corps tel que l'acquéreur l'écrit : les champs absents ne sont pas envoyés. */
    @Override
    protected ResultActions authorize(AuthorizationRequest request) throws Exception {
        return mvc.perform(post("/api/switch/authorizations").with(TestJwt.acquirer())
                .header("X-Transaction-Id", request.transactionId().toString())
                .header("Idempotency-Key", request.transactionId().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.copy().setSerializationInclusion(JsonInclude.Include.NON_NULL)
                        .writeValueAsString(request)));
    }

    @Test
    void authorized_decision_replay_and_journal_follow_the_contract() throws Exception {
        UUID tx = UUID.randomUUID();
        issuerAnswers(tx, authorized(tx));

        authorize(SwitchFixtures.request(tx, 1250))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        authorize(SwitchFixtures.request(tx, 1250))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        authorize(SwitchFixtures.request(tx, 9999))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(SWITCH_SPEC));

        mvc.perform(get("/api/switch/transactions/{id}", tx).with(TestJwt.user("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(get("/api/switch/transactions/{id}", UUID.randomUUID()).with(TestJwt.user("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(get("/api/switch/transactions").param("status", "AUTORISEE").param("merchantId", "MERCHANT-1")
                        .param("size", "5").with(TestJwt.user("RESILIENCE_TESTER")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
    }

    @Test
    void circuits_follow_the_contract() throws Exception {
        mvc.perform(get("/api/switch/admin/circuits").with(TestJwt.user("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
    }

    @Test
    void refusals_follow_the_contract() throws Exception {
        UUID refused = UUID.randomUUID();
        issuerAnswers(refused, decision(refused, "\"status\":\"REFUSEE\",\"refusalCode\":\"CARTE_BLOQUEE\""));
        authorize(SwitchFixtures.request(refused, 1250))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refusalCode").value("CARTE_BLOQUEE"))
                .andExpect(openApi().isValid(SWITCH_SPEC));

        // Émetteur injoignable (connexion refusée) : refus BANQUE_INDISPONIBLE
        authorize(SwitchFixtures.request(UUID.randomUUID(), 1250, BANK_DOWN_PAN, Channel.POS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"))
                .andExpect(openApi().isValid(SWITCH_SPEC));

        authorize(SwitchFixtures.request(UUID.randomUUID(), 1250, SwitchFixtures.UNKNOWN_BIN_PAN, Channel.POS))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(openApi().isValid(SWITCH_SPEC));
    }

    @Test
    void ambiguous_issuer_answer_stays_pending_as_the_contract_says() throws Exception {
        UUID tx = UUID.randomUUID();
        // Coupure pendant la réponse : C a peut-être décidé, le switch ne sait pas → EN_ATTENTE (jamais AUTORISEE)
        issuerAnswers(tx, aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));

        authorize(SwitchFixtures.request(tx, 1250))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(openApi().isValid(SWITCH_SPEC));
    }

    @Test
    void otp_relay_follows_the_contract() throws Exception {
        UUID tx = UUID.randomUUID();
        issuerAnswers(tx, decision(tx, "\"status\":\"EN_ATTENTE\",\"pendingReason\":\"OTP_REQUIRED\","
                + "\"otpExpiresAt\":\"2026-12-12T10:05:00Z\",\"otpAttemptsLeft\":3"));
        authorize(SwitchFixtures.request(tx, 1250, SwitchFixtures.BANK_C_PAN, Channel.ECOMMERCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"))
                .andExpect(openApi().isValid(SWITCH_SPEC));

        ISSUER.stubFor(WireMock.post(urlEqualTo("/api/issuer/otp/verify")).willReturn(authorized(tx)));
        mvc.perform(post("/api/switch/authorizations/{id}/otp", tx).with(TestJwt.acquirer())
                        .header("X-Transaction-Id", tx.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"otp\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(openApi().isValid(SWITCH_SPEC));
    }

    @Test
    void capture_and_cancellation_follow_the_contract() throws Exception {
        UUID captured = authorizedTransaction();
        capture(captured, 5000).andExpect(status().isUnprocessableEntity()).andExpect(openApi().isValid(SWITCH_SPEC));
        issuerCaptures(captured(captured, 1000));
        capture(captured, 1000).andExpect(status().isOk()).andExpect(openApi().isValid(SWITCH_SPEC));
        capture(captured, 1000).andExpect(status().isOk()).andExpect(openApi().isValid(SWITCH_SPEC));
        capture(captured, 900).andExpect(status().isConflict()).andExpect(openApi().isValid(SWITCH_SPEC));
        capture(UUID.randomUUID(), 900).andExpect(status().isNotFound()).andExpect(openApi().isValid(SWITCH_SPEC));
        cancel(captured).andExpect(status().isConflict()).andExpect(openApi().isValid(SWITCH_SPEC));

        UUID cancelled = authorizedTransaction();
        issuerReverses(reversed(cancelled, "RELEASED"));
        cancel(cancelled).andExpect(status().isOk()).andExpect(openApi().isValid(SWITCH_SPEC));
        cancel(cancelled).andExpect(status().isOk()).andExpect(openApi().isValid(SWITCH_SPEC));

        UUID unreachable = authorizedTransaction();
        issuerReverses(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));
        cancel(unreachable).andExpect(status().isServiceUnavailable()).andExpect(openApi().isValid(SWITCH_SPEC));
        issuerCaptures(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));
        capture(unreachable, 1250).andExpect(status().isServiceUnavailable()).andExpect(openApi().isValid(SWITCH_SPEC));
    }

    @Test
    void refunds_follow_the_contract() throws Exception {
        UUID tx = capturedTransaction();
        UUID refundId = UUID.randomUUID();
        issuerRefunds(refundId, refunded(refundId, tx, 250, 250, "CAPTUREE"));
        refund(refundId, tx, 250).andExpect(status().isOk()).andExpect(openApi().isValid(SWITCH_SPEC));
        refund(refundId, tx, 250).andExpect(status().isOk()).andExpect(openApi().isValid(SWITCH_SPEC));
        refund(refundId, tx, 300).andExpect(status().isConflict()).andExpect(openApi().isValid(SWITCH_SPEC));
        UUID excessive = UUID.randomUUID();
        issuerRefunds(excessive, problem(422, "REMBOURSEMENT_EXCESSIF"));
        refund(excessive, tx, 1100).andExpect(status().isUnprocessableEntity()).andExpect(openApi().isValid(SWITCH_SPEC));
        UUID unreachable = UUID.randomUUID();
        issuerRefunds(unreachable, aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));
        refund(unreachable, tx, 100).andExpect(status().isServiceUnavailable()).andExpect(openApi().isValid(SWITCH_SPEC));
        refund(UUID.randomUUID(), UUID.randomUUID(), 100).andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SWITCH_SPEC));
    }

    @Test
    void fault_mode_administration_follows_the_contract() throws Exception {
        mvc.perform(post("/api/switch/admin/fault-mode").with(TestJwt.user("RESILIENCE_TESTER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"issuerId\":\"BANK_C\",\"mode\":\"SLOW_BANK\",\"delayMs\":200,\"durationSeconds\":60}"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(post("/api/switch/admin/fault-mode").with(TestJwt.user("RESILIENCE_TESTER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"issuerId\":\"ALL\",\"mode\":\"NONE\"}"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(post("/api/switch/admin/fault-mode").with(TestJwt.user("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"issuerId\":\"BANK_C\",\"mode\":\"BANK_DOWN\"}"))
                .andExpect(status().isForbidden())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(post("/api/switch/admin/fault-mode").with(TestJwt.user("RESILIENCE_TESTER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"issuerId\":\"BANK_C\",\"mode\":\"SLOW_BANK\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(post("/api/switch/admin/fault-mode").with(TestJwt.user("RESILIENCE_TESTER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"issuerId\":\"BANK_C\",\"mode\":\"LOST_RESPONSE\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/switch/admin/fault-mode").with(TestJwt.user("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].mode").value("LOST_RESPONSE"))
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(delete("/api/switch/admin/fault-mode").with(TestJwt.user("RESILIENCE_TESTER")))
                .andExpect(status().isNoContent())
                .andExpect(openApi().isValid(SWITCH_SPEC));
    }

    @Test
    void clearing_files_follow_the_contract() throws Exception {
        String created = mvc.perform(post("/api/switch/clearing/files").with(TestJwt.user("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessDate\":\"2025-04-01\",\"issuerId\":\"BANK_C\"}"))
                .andExpect(status().isCreated())
                .andExpect(openApi().isValid(SWITCH_SPEC))
                .andReturn().getResponse().getContentAsString();
        String fileId = json.readTree(created).get(0).get("fileId").asText();

        mvc.perform(post("/api/switch/clearing/files").with(TestJwt.user("RESILIENCE_TESTER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"businessDate\":\"2025-04-02\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(get("/api/switch/clearing/files").param("businessDate", "2025-04-01").with(TestJwt.acquirer()))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(get("/api/switch/clearing/files/" + fileId).with(TestJwt.acquirer()))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(get("/api/switch/clearing/files/" + fileId + "/content").with(TestJwt.acquirer())
                        .accept("text/csv"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(get("/api/switch/clearing/files/" + UUID.randomUUID()).with(TestJwt.user("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(post("/api/switch/clearing/files").with(TestJwt.user("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"businessDate\":\"2099-01-01\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(post("/api/switch/clearing/files").with(TestJwt.user("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessDate\":\"2025-04-01\",\"issuerId\":\"BANK_Z\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(openApi().isValid(SWITCH_SPEC));
        mvc.perform(post("/api/switch/clearing/files").with(TestJwt.acquirer())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(openApi().isValid(SWITCH_SPEC));
    }
}
