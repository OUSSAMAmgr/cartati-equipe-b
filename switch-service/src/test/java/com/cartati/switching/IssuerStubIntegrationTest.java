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

    static {
        ISSUER.start();
    }

    @DynamicPropertySource
    static void issuers(DynamicPropertyRegistry registry) {
        registry.add("cartati.switch.issuers[BANK_C].base-url", ISSUER::baseUrl);
        registry.add("cartati.switch.issuers[BANK_DOWN].base-url", () -> "http://127.0.0.1:1");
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
}
