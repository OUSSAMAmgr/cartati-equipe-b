package com.cartati.token.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.token.PostgresIntegrationTest;
import com.cartati.token.crypto.CryptogramSigner;
import com.cartati.token.domain.IssuedCryptogram;
import com.cartati.token.domain.PaymentToken;
import com.cartati.token.repository.IssuedCryptogramRepository;
import com.cartati.token.repository.PaymentTokenRepository;
import com.cartati.token.support.TestJwt;
import com.cartati.token.support.TokenFixtures;
import com.cartati.token.support.WalletSteps;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Cryptogrammes et anti-rejeu sur un vrai PostgreSQL (verrous et mises à jour conditionnelles). */
class CryptogramIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private PaymentTokenRepository tokens;

    @Autowired
    private IssuedCryptogramRepository cryptograms;

    @Autowired
    private CryptogramSigner signer;

    private WalletSteps wallet;
    private UUID alice;
    private String token;

    @BeforeEach
    void provision() throws Exception {
        wallet = new WalletSteps(mvc, json);
        alice = UUID.randomUUID();
        token = wallet.provision(alice);
    }

    @Test
    void the_owner_gets_single_use_cryptograms_with_an_increasing_atc() throws Exception {
        JsonNode first = wallet.cryptogram(token, alice, 1250);
        JsonNode second = wallet.cryptogram(token, alice, 1250);
        assertThat(first.get("atc").asLong()).isEqualTo(1);
        assertThat(second.get("atc").asLong()).isEqualTo(2);
        assertThat(first.get("cryptogram").asText()).isNotEqualTo(second.get("cryptogram").asText());
        assertThat(first.get("amount").asLong()).isEqualTo(1250);
        Instant issued = Instant.parse(first.get("issuedAt").asText());
        assertThat(Instant.parse(first.get("expiresAt").asText())).isEqualTo(issued.plusSeconds(60));
        assertThat(first.toString()).doesNotContain(TokenFixtures.PAN);
        mvc.perform(get("/api/token/tokens").with(TestJwt.cardholder(alice)))
                .andExpect(jsonPath("$[0].lastAtc").value(2));
    }

    @Test
    void only_the_owner_of_an_active_token_gets_a_cryptogram() throws Exception {
        wallet.requestCryptogram(token, UUID.randomUUID(), 1250)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"));
        wallet.requestCryptogram("9900000000000000", alice, 1250)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TOKEN_INCONNU"));
        mvc.perform(post("/api/token/tokens/{token}/cryptograms", token).with(TestJwt.switchService())
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1250}")).andExpect(status().isForbidden());
        wallet.requestCryptogram(token, alice, 0).andExpect(status().isBadRequest());

        mvc.perform(delete("/api/token/tokens/{token}", token).with(TestJwt.cardholder(alice))).andExpect(status().isNoContent());
        wallet.requestCryptogram(token, alice, 1250)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOKEN_INACTIF"));
    }

    @Test
    void the_switch_gets_the_pan_once_and_the_same_cryptogram_twice_is_refused() throws Exception {
        JsonNode qr = wallet.cryptogram(token, alice, 1250);
        UUID payment = UUID.randomUUID();

        wallet.detokenize(payment, qr, 1250)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(payment.toString()))
                .andExpect(jsonPath("$.card.pan").value(TokenFixtures.PAN))
                .andExpect(jsonPath("$.card.expiryMonth").value(12))
                .andExpect(jsonPath("$.card.cvv").doesNotExist());
        // QR intercepté et rejoué pour un autre paiement : refusé
        wallet.detokenize(UUID.randomUUID(), qr, 1250)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CRYPTOGRAMME_REJOUE"));
        // Même paiement renvoyé (retry) : même réponse, rien de plus n'est consommé
        wallet.detokenize(payment, qr, 1250)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.card.pan").value(TokenFixtures.PAN));
    }

    @Test
    void a_cryptogram_for_another_amount_or_altered_is_invalid() throws Exception {
        JsonNode qr = wallet.cryptogram(token, alice, 1250);
        wallet.detokenize(UUID.randomUUID(), qr, 99_900)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CRYPTOGRAMME_INVALIDE"));
        String altered = qr.get("cryptogram").asText();
        altered = (altered.charAt(0) == 'A' ? "B" : "A") + altered.substring(1);
        wallet.detokenize(UUID.randomUUID(), token, altered, qr.get("atc").asLong(), 1250)
                .andExpect(jsonPath("$.code").value("CRYPTOGRAMME_INVALIDE"));
        wallet.detokenize(UUID.randomUUID(), token, qr.get("cryptogram").asText(), 99, 1250)
                .andExpect(jsonPath("$.code").value("CRYPTOGRAMME_INVALIDE"));
        // Le bon cryptogramme reste utilisable : les tentatives ratées ne l'ont pas consommé
        wallet.detokenize(UUID.randomUUID(), qr, 1250).andExpect(status().isOk());
    }

    @Test
    void a_cryptogram_older_than_60_seconds_is_expired() throws Exception {
        PaymentToken vaulted = tokens.findByToken(token).orElseThrow();
        Instant issuedAt = Instant.now().minus(Duration.ofSeconds(61)).truncatedTo(ChronoUnit.MICROS);
        cryptograms.save(IssuedCryptogram.issue(vaulted.getId(), 1, 1250, "MAD", issuedAt, issuedAt.plusSeconds(60)));
        String cryptogram = signer.sign(token, 1250, "MAD", 1, issuedAt);

        wallet.detokenize(UUID.randomUUID(), token, cryptogram, 1, 1250)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CRYPTOGRAMME_EXPIRE"));
    }

    @Test
    void an_older_cryptogram_is_refused_once_a_newer_one_was_used() throws Exception {
        JsonNode older = wallet.cryptogram(token, alice, 1250);
        JsonNode newer = wallet.cryptogram(token, alice, 1250);
        wallet.detokenize(UUID.randomUUID(), newer, 1250).andExpect(status().isOk());
        wallet.detokenize(UUID.randomUUID(), older, 1250)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CRYPTOGRAMME_REJOUE"));
    }

    @Test
    void a_suspended_token_cannot_be_detokenized() throws Exception {
        JsonNode qr = wallet.cryptogram(token, alice, 1250);
        mvc.perform(delete("/api/token/tokens/{token}", token).with(TestJwt.issuer())).andExpect(status().isNoContent());
        wallet.detokenize(UUID.randomUUID(), qr, 1250)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TOKEN_INACTIF"));
    }

    @Test
    void only_the_switch_can_detokenize_and_the_transaction_id_must_match() throws Exception {
        JsonNode qr = wallet.cryptogram(token, alice, 1250);
        UUID payment = UUID.randomUUID();
        String body = "{\"transactionId\":\"" + payment + "\",\"token\":\"" + token + "\",\"cryptogram\":\""
                + qr.get("cryptogram").asText() + "\",\"atc\":1,\"amount\":1250}";
        mvc.perform(post("/api/token/detokenize").with(TestJwt.issuer()).header("X-Transaction-Id", payment.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/token/detokenize").with(TestJwt.cardholder(alice)).header("X-Transaction-Id", payment.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/token/detokenize").with(TestJwt.switchService())
                        .header("X-Transaction-Id", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        wallet.detokenize(UUID.randomUUID(), "9900000000000000", qr.get("cryptogram").asText(), 1, 1250)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TOKEN_INCONNU"));
        // Rien n'a été consommé par les appels refusés
        wallet.detokenize(payment, qr, 1250).andExpect(status().isOk());
    }

    @Test
    void the_same_cryptogram_sent_concurrently_succeeds_only_once() throws Exception {
        JsonNode qr = wallet.cryptogram(token, alice, 1250);
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return wallet.detokenize(UUID.randomUUID(), qr, 1250).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
            assertThat(statuses).filteredOn(s -> s == 422).hasSize(threads - 1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrent_cryptogram_requests_get_distinct_atcs() throws Exception {
        int threads = 6;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Long>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return wallet.cryptogram(token, alice, 500).get("atc").asLong();
                }));
            }
            start.countDown();
            Set<Long> atcs = new HashSet<>();
            for (Future<Long> result : results) {
                atcs.add(result.get());
            }
            assertThat(atcs).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 5L, 6L);
        } finally {
            pool.shutdownNow();
        }
    }
}
