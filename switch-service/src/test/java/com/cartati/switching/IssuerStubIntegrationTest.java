package com.cartati.switching;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.cartati.switching.domain.BinRange;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.fault.FaultModeService;
import com.cartati.switching.repository.BinRangeRepository;
import com.cartati.switching.support.TestJwt;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;

/**
 * Tests avec un émetteur simulé : BANK_C = WireMock (réponses, lenteur, pannes choisies par test) ;
 * BANK_DOWN (BIN 777777) = port fermé, connexion refusée. Circuits remis à zéro et pannes levées avant chaque test.
 */
public abstract class IssuerStubIntegrationTest extends PostgresIntegrationTest {

    protected static final WireMockServer ISSUER = new WireMockServer(options().dynamicPort());
    protected static final String BANK_DOWN_PAN = "7777770000000001";

    /** Token-service simulé (paiements WALLET, lot L15). */
    protected static final WireMockServer TOKENS = new WireMockServer(options().dynamicPort());

    static {
        ISSUER.start();
        TOKENS.start();
    }

    @DynamicPropertySource
    static void issuers(DynamicPropertyRegistry registry) {
        registry.add("cartati.switch.issuers[BANK_C].base-url", ISSUER::baseUrl);
        registry.add("cartati.switch.issuers[BANK_DOWN].base-url", () -> "http://127.0.0.1:1");
        registry.add("cartati.switch.token-service.base-url", TOKENS::baseUrl);
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    @Autowired
    protected CircuitBreakerRegistry circuitBreakers;

    @Autowired
    private BinRangeRepository binRanges;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    protected FaultModeService faultModes;

    @BeforeEach
    void resetIssuers() {
        ISSUER.resetAll();
        TOKENS.resetAll();
        faultModes.clear("test");
        circuitBreakers.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
        if (binRanges.findIssuerIdForBin(777777).isEmpty()) {
            binRanges.save(BinRange.create(777777, 777777, "BANK_DOWN", Instant.now()));
        }
        redis.delete(redis.keys("cartati:switch:bin-routes::*"));
    }

    protected ResultActions authorize(AuthorizationRequest request) throws Exception {
        return mvc.perform(post("/api/switch/authorizations").with(TestJwt.acquirer())
                .header("X-Transaction-Id", request.transactionId().toString())
                .header("Idempotency-Key", request.transactionId().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)));
    }

    /** Réponse d'autorisation de l'émetteur pour ce transactionId. */
    protected static void issuerAnswers(UUID transactionId, ResponseDefinitionBuilder response) {
        ISSUER.stubFor(WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath(
                        "$.transactionId", equalTo(transactionId.toString())))
                .willReturn(response));
    }

    protected static ResponseDefinitionBuilder decision(UUID transactionId, String fields) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"transactionId\":\"" + transactionId + "\",\"amount\":1250,"
                        + "\"maskedPan\":\"453210******0010\",\"respondedAt\":\"2026-12-12T10:00:01Z\"," + fields + "}");
    }

    protected static ResponseDefinitionBuilder authorized(UUID transactionId) {
        return decision(transactionId, "\"status\":\"AUTORISEE\",\"authorizationCode\":\"A1B2C3\"");
    }

    /** Transaction AUTORISEE de 1250 centimes inscrite au journal (autorisation passée par l'émetteur simulé). */
    protected UUID authorizedTransaction() throws Exception {
        UUID transactionId = UUID.randomUUID();
        issuerAnswers(transactionId, authorized(transactionId));
        authorize(com.cartati.switching.support.SwitchFixtures.request(transactionId, 1250));
        return transactionId;
    }

    protected ResultActions capture(UUID transactionId, long amount) throws Exception {
        return mvc.perform(post("/api/switch/captures").with(TestJwt.acquirer())
                .header("X-Transaction-Id", transactionId.toString())
                .header("Idempotency-Key", transactionId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"" + transactionId + "\",\"amount\":" + amount + "}"));
    }

    protected ResultActions cancel(UUID transactionId) throws Exception {
        return mvc.perform(post("/api/switch/authorizations/{id}/cancel", transactionId).with(TestJwt.acquirer())
                .header("X-Transaction-Id", transactionId.toString()));
    }

    /** Réponse de l'émetteur à une capture. */
    protected static void issuerCaptures(ResponseDefinitionBuilder response) {
        ISSUER.stubFor(WireMock.post(urlEqualTo("/api/issuer/captures")).willReturn(response));
    }

    protected static ResponseDefinitionBuilder captured(UUID transactionId, long amount) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"transactionId\":\"" + transactionId + "\",\"status\":\"CAPTUREE\",\"capturedAmount\":"
                        + amount + ",\"capturedAt\":\"2026-12-12T11:00:00Z\"}");
    }

    /** Réponse de l'émetteur à un reversal (voie HTTP). */
    protected static void issuerReverses(ResponseDefinitionBuilder response) {
        ISSUER.stubFor(WireMock.post(urlEqualTo("/api/issuer/reversals")).willReturn(response));
    }

    protected static ResponseDefinitionBuilder reversed(UUID transactionId, String result) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"transactionId\":\"" + transactionId + "\",\"result\":\"" + result
                        + "\",\"status\":\"ANNULEE\",\"processedAt\":\"2026-12-12T11:00:00Z\"}");
    }

    /** Transaction capturée de 1250 centimes. */
    protected UUID capturedTransaction() throws Exception {
        UUID transactionId = authorizedTransaction();
        issuerCaptures(captured(transactionId, 1250));
        capture(transactionId, 1250);
        ISSUER.resetRequests();
        return transactionId;
    }

    protected ResultActions refund(UUID refundId, UUID transactionId, long amount) throws Exception {
        return mvc.perform(post("/api/switch/refunds").with(TestJwt.acquirer())
                .header("X-Transaction-Id", transactionId.toString())
                .header("Idempotency-Key", refundId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refundId\":\"" + refundId + "\",\"transactionId\":\"" + transactionId
                        + "\",\"amount\":" + amount + "}"));
    }

    /** Réponse de l'émetteur au remboursement {@code refundId}. */
    protected static void issuerRefunds(UUID refundId, ResponseDefinitionBuilder response) {
        ISSUER.stubFor(WireMock.post(urlEqualTo("/api/issuer/refunds"))
                .withRequestBody(matchingJsonPath("$.refundId", equalTo(refundId.toString())))
                .willReturn(response));
    }

    protected static ResponseDefinitionBuilder refunded(UUID refundId, UUID transactionId, long amount, long total,
                                                        String status) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"refundId\":\"" + refundId + "\",\"transactionId\":\"" + transactionId + "\",\"amount\":"
                        + amount + ",\"refundedTotal\":" + total + ",\"status\":\"" + status
                        + "\",\"creditedAccount\":\"CARD_ACCOUNT\",\"refundedAt\":\"2026-12-12T12:00:00Z\"}");
    }

    protected static ResponseDefinitionBuilder problem(int status, String code) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/problem+json")
                .withBody("{\"status\":" + status + ",\"code\":\"" + code + "\"}");
    }
}
