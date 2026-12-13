package com.cartati.token.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.cartati.token.PostgresIntegrationTest;
import com.cartati.token.crypto.PanCipher;
import com.cartati.token.dto.CardData;
import com.cartati.token.dto.ProvisioningRequest;
import com.cartati.token.support.TestJwt;
import com.cartati.token.support.TokenFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Provisioning, liste et suppression des tokens, sur un vrai PostgreSQL. */
class TokenVaultIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PanCipher cipher;

    private ResultActions provision(ProvisioningRequest request, RequestPostProcessor caller) throws Exception {
        return mvc.perform(post("/api/token/tokens").with(caller)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    private JsonNode provisioned(ProvisioningRequest request) throws Exception {
        String body = provision(request, TestJwt.issuer()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    @Test
    void provisioning_returns_a_token_and_never_the_pan() throws Exception {
        UUID card = UUID.randomUUID();
        provision(TokenFixtures.provisioning(card, UUID.randomUUID(), "pixel-8"), TestJwt.issuer())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").value(org.hamcrest.Matchers.matchesPattern("^990000[0-9]{10}$")))
                .andExpect(jsonPath("$.cardId").value(card.toString()))
                .andExpect(jsonPath("$.maskedPan").value("453210******" + TokenFixtures.PAN.substring(12)))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.deviceId").value("pixel-8"))
                .andExpect(r -> assertThat(r.getResponse().getContentAsString()).doesNotContain(TokenFixtures.PAN));
    }

    @Test
    void the_pan_is_stored_encrypted_and_the_cvv_is_not_stored() throws Exception {
        String token = provisioned(TokenFixtures.provisioning(UUID.randomUUID(), UUID.randomUUID(), "pixel-8"))
                .get("token").asText();
        byte[] stored = jdbc.queryForObject("SELECT pan_ciphertext FROM tokens WHERE token = ?", byte[].class, token);
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(TokenFixtures.PAN);
        assertThat(cipher.decrypt(stored)).isEqualTo(TokenFixtures.PAN);
        String row = jdbc.queryForMap("SELECT * FROM tokens WHERE token = ?", token).toString();
        assertThat(row).doesNotContain(TokenFixtures.PAN).doesNotContain("cvv");
    }

    @Test
    void provisioning_is_idempotent_per_card_and_device() throws Exception {
        UUID card = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        String first = provisioned(TokenFixtures.provisioning(card, user, "pixel-8")).get("token").asText();
        String again = provisioned(TokenFixtures.provisioning(card, user, "pixel-8")).get("token").asText();
        String otherPhone = provisioned(TokenFixtures.provisioning(card, user, "iphone-15")).get("token").asText();
        assertThat(again).isEqualTo(first);
        assertThat(otherPhone).isNotEqualTo(first);
    }

    @Test
    void concurrent_provisioning_of_the_same_card_creates_a_single_token() throws Exception {
        UUID card = UUID.randomUUID();
        ProvisioningRequest request = TokenFixtures.provisioning(card, UUID.randomUUID(), "pixel-8");
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return provisioned(request).get("token").asText();
                }));
            }
            start.countDown();
            Set<String> tokens = new HashSet<>();
            for (Future<String> result : results) {
                tokens.add(result.get());
            }
            assertThat(tokens).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tokens WHERE card_id = ?", Long.class, card)).isEqualTo(1L);
    }

    @Test
    void only_the_issuer_service_can_provision() throws Exception {
        ProvisioningRequest request = TokenFixtures.provisioning(UUID.randomUUID(), UUID.randomUUID(), "pixel-8");
        provision(request, TestJwt.cardholder(UUID.randomUUID())).andExpect(status().isForbidden());
        provision(request, TestJwt.switchService())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"));
    }

    @Test
    void an_invalid_pan_is_refused() throws Exception {
        ProvisioningRequest wrongLuhn = new ProvisioningRequest(UUID.randomUUID(), UUID.randomUUID(), null, "pixel-8",
                new CardData(TokenFixtures.PAN.substring(0, 15) + ((TokenFixtures.PAN.charAt(15) - '0' + 1) % 10),
                        12, 2030, null));
        provision(wrongLuhn, TestJwt.issuer())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void a_cardholder_lists_only_his_tokens() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        String token = provisioned(TokenFixtures.provisioning(card, alice, "pixel-8")).get("token").asText();
        provisioned(TokenFixtures.provisioning(UUID.randomUUID(), UUID.randomUUID(), "pixel-8"));

        mvc.perform(get("/api/token/tokens").with(TestJwt.cardholder(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].token").value(token));
        mvc.perform(get("/api/token/tokens").param("cardId", UUID.randomUUID().toString()).with(TestJwt.cardholder(alice)))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/token/tokens").param("cardId", card.toString()).with(TestJwt.issuer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].token").value(token));
        mvc.perform(get("/api/token/tokens").with(TestJwt.switchService())).andExpect(status().isForbidden());
    }

    @Test
    void the_owner_suspends_a_token_and_a_new_provisioning_creates_another_one() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        String token = provisioned(TokenFixtures.provisioning(card, alice, "pixel-8")).get("token").asText();

        mvc.perform(delete("/api/token/tokens/{token}", token).with(TestJwt.cardholder(UUID.randomUUID())))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/token/tokens/{token}", token).with(TestJwt.cardholder(alice)))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/token/tokens/{token}", token).with(TestJwt.issuer()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/token/tokens").with(TestJwt.cardholder(alice)))
                .andExpect(jsonPath("$[0].status").value("SUSPENDED"));

        String renewed = provisioned(TokenFixtures.provisioning(card, alice, "pixel-8")).get("token").asText();
        assertThat(renewed).isNotEqualTo(token);
    }

    @Test
    void an_unknown_token_is_a_404() throws Exception {
        mvc.perform(delete("/api/token/tokens/{token}", "9900000000000000").with(TestJwt.issuer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TOKEN_INCONNU"));
    }
}
