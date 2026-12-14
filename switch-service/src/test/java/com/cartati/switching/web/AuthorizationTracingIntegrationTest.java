package com.cartati.switching.web;

import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.http.MediaType;

import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.support.SwitchFixtures;
import com.cartati.switching.support.TestJwt;

/**
 * Traçage distribué (L16) : la trace reçue de l'acquéreur (traceparent + baggage transactionId) se prolonge
 * jusqu'à l'émetteur, bien que l'appel parte d'un thread virtuel (TimeLimiter).
 */
@AutoConfigureObservability(metrics = false)
class AuthorizationTracingIntegrationTest extends IssuerStubIntegrationTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Test
    void issuer_call_continues_the_acquirer_trace_with_transaction_id_in_baggage() throws Exception {
        UUID id = UUID.randomUUID();
        issuerAnswers(id, authorized(id));

        mvc.perform(post("/api/switch/authorizations").with(TestJwt.acquirer())
                        .header("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01")
                        .header("baggage", "transactionId=" + id)
                        .header("X-Transaction-Id", id.toString())
                        .header("Idempotency-Key", id.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(SwitchFixtures.request(id, 1250))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"));

        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withHeader("traceparent", matching("00-" + TRACE_ID + "-[0-9a-f]{16}-01"))
                .withHeader("baggage", containing("transactionId=" + id)));
    }
}
