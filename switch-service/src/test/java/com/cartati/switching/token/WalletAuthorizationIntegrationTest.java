package com.cartati.switching.token;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.repository.SwitchTransactionRepository;
import com.cartati.switching.support.SwitchFixtures;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;

/**
 * Paiements WALLET : le switch fait vérifier le cryptogramme par le token-service (WireMock) AVANT l'émetteur.
 * Un QR rejoué est refusé ici, FRAUDE_SUSPECTEE, sans que l'émetteur ne soit jamais appelé.
 */
class WalletAuthorizationIntegrationTest extends IssuerStubIntegrationTest {

    static final String CRYPTOGRAM = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-abcd";

    @Autowired
    private SwitchTransactionRepository transactions;

    static void tokenServiceAnswers(ResponseDefinitionBuilder response) {
        TOKENS.stubFor(WireMock.post(urlEqualTo("/api/token/detokenize")).willReturn(response));
    }

    static ResponseDefinitionBuilder detokenized(UUID transactionId) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"transactionId\":\"" + transactionId + "\",\"cardId\":\"" + UUID.randomUUID()
                        + "\",\"card\":{\"pan\":\"" + SwitchFixtures.BANK_C_PAN + "\",\"expiryMonth\":12,\"expiryYear\":2030}}");
    }

    static ResponseDefinitionBuilder refused(String code) {
        return aResponse().withStatus(422).withHeader("Content-Type", "application/problem+json")
                .withBody("{\"status\":422,\"code\":\"" + code + "\",\"title\":\"Refus\"}");
    }

    @Test
    void a_valid_qr_is_detokenized_then_routed_to_the_issuer_with_the_real_pan() throws Exception {
        UUID tx = UUID.randomUUID();
        tokenServiceAnswers(detokenized(tx));
        issuerAnswers(tx, authorized(tx));

        authorize(SwitchFixtures.walletRequest(tx, 1250, CRYPTOGRAM, 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.issuerId").value("BANK_C"))
                .andExpect(jsonPath("$.maskedPan").value("453210******0010"));

        TOKENS.verify(postRequestedFor(urlEqualTo("/api/token/detokenize"))
                .withHeader("X-Transaction-Id", equalTo(tx.toString()))
                .withRequestBody(matchingJsonPath("$.token", equalTo(SwitchFixtures.WALLET_TOKEN)))
                .withRequestBody(matchingJsonPath("$.atc", equalTo("3")))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("1250"))));
        ISSUER.verify(postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.channel", equalTo("WALLET")))
                .withRequestBody(matchingJsonPath("$.tokenized", equalTo("true")))
                .withRequestBody(matchingJsonPath("$.card.pan", equalTo(SwitchFixtures.BANK_C_PAN))));
        assertThat(transactions.findById(tx).orElseThrow().getMaskedPan()).isEqualTo("453210******0010");
    }

    @Test
    void a_replayed_cryptogram_is_refused_by_the_switch_without_calling_the_issuer() throws Exception {
        UUID tx = UUID.randomUUID();
        tokenServiceAnswers(refused("CRYPTOGRAMME_REJOUE"));

        authorize(SwitchFixtures.walletRequest(tx, 1250, CRYPTOGRAM, 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"))
                .andExpect(jsonPath("$.issuerId").value("TOKEN_SERVICE"))
                .andExpect(jsonPath("$.maskedPan").value("990000******7893"));

        assertThat(ISSUER.getAllServeEvents()).isEmpty();
        assertThat(transactions.findById(tx).orElseThrow().getRefusalCode().name()).isEqualTo("FRAUDE_SUSPECTEE");
    }

    @Test
    void an_unknown_token_or_an_invalid_cryptogram_is_a_suspected_fraud() throws Exception {
        TOKENS.stubFor(WireMock.post(urlEqualTo("/api/token/detokenize")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json").withBody("{\"status\":404,\"code\":\"TOKEN_INCONNU\"}")));
        authorize(SwitchFixtures.walletRequest(UUID.randomUUID(), 1250, CRYPTOGRAM, 1))
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"));
        tokenServiceAnswers(refused("CRYPTOGRAMME_INVALIDE"));
        authorize(SwitchFixtures.walletRequest(UUID.randomUUID(), 1250, CRYPTOGRAM, 1))
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"));
        assertThat(ISSUER.getAllServeEvents()).isEmpty();
    }

    @Test
    void the_same_payment_sent_twice_is_answered_from_the_journal() throws Exception {
        UUID tx = UUID.randomUUID();
        tokenServiceAnswers(detokenized(tx));
        issuerAnswers(tx, authorized(tx));

        authorize(SwitchFixtures.walletRequest(tx, 1250, CRYPTOGRAM, 3)).andExpect(jsonPath("$.status").value("AUTORISEE"));
        authorize(SwitchFixtures.walletRequest(tx, 1250, CRYPTOGRAM, 3))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        // Ni le token-service ni l'émetteur ne sont rappelés : un seul débit
        TOKENS.verify(1, postRequestedFor(urlEqualTo("/api/token/detokenize")));
        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
        // Même transactionId, autre QR : conflit
        authorize(SwitchFixtures.walletRequest(tx, 1250, CRYPTOGRAM, 4))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void a_token_service_down_or_too_slow_refuses_without_debit() throws Exception {
        TOKENS.stubFor(WireMock.post(urlEqualTo("/api/token/detokenize"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        authorize(SwitchFixtures.walletRequest(UUID.randomUUID(), 1250, CRYPTOGRAM, 1))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));

        UUID slow = UUID.randomUUID();
        tokenServiceAnswers(detokenized(slow).withFixedDelay(1_500));
        long start = System.nanoTime();
        authorize(SwitchFixtures.walletRequest(slow, 1250, CRYPTOGRAM, 2))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(1_450);
        assertThat(ISSUER.getAllServeEvents()).isEmpty();
    }

    @Test
    void the_circuit_opens_when_the_token_service_keeps_failing() throws Exception {
        TOKENS.stubFor(WireMock.post(urlEqualTo("/api/token/detokenize")).willReturn(aResponse().withStatus(503)));
        for (int i = 0; i < 4; i++) {
            authorize(SwitchFixtures.walletRequest(UUID.randomUUID(), 1250, CRYPTOGRAM, i + 1))
                    .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));
        }
        int callsBefore = TOKENS.getAllServeEvents().size();
        authorize(SwitchFixtures.walletRequest(UUID.randomUUID(), 1250, CRYPTOGRAM, 9))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));
        assertThat(TOKENS.getAllServeEvents()).hasSize(callsBefore);
        assertThat(circuitBreakers.circuitBreaker("token-service").getState().name()).isEqualTo("OPEN");
    }
}
