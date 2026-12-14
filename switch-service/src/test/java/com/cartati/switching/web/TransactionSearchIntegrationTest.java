package com.cartati.switching.web;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.support.SwitchFixtures;
import com.cartati.switching.support.TestJwt;

/** Journal de la console (CFL-83) : filtres combinés, tri par date décroissante, pagination bornée, rôles. */
class TransactionSearchIntegrationTest extends IssuerStubIntegrationTest {

    private String merchantId;
    private UUID authorizedId;
    private UUID refusedId;

    @BeforeEach
    void journal() throws Exception {
        // Commerçant propre au test : le journal est partagé par les classes de test
        merchantId = "M-SEARCH-" + UUID.randomUUID().toString().substring(0, 8);
        authorizedId = UUID.randomUUID();
        issuerAnswers(authorizedId, authorized(authorizedId));
        authorize(forMerchant(authorizedId, 1250));
        refusedId = UUID.randomUUID();
        issuerAnswers(refusedId, decision(refusedId, "\"status\":\"REFUSEE\",\"refusalCode\":\"SOLDE_INSUFFISANT\""));
        authorize(forMerchant(refusedId, 990));
    }

    private AuthorizationRequest forMerchant(UUID transactionId, long amount) {
        AuthorizationRequest base = SwitchFixtures.request(transactionId, amount);
        return new AuthorizationRequest(transactionId, base.acquirerId(), merchantId, base.merchantName(),
                base.merchantCountry(), amount, base.currency(), base.channel(), base.card(), null, Instant.now());
    }

    @Test
    void filters_by_status_and_sorts_most_recent_first() throws Exception {
        mvc.perform(get("/api/switch/transactions").param("merchantId", merchantId).with(TestJwt.user("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].transactionId").value(refusedId.toString()))
                .andExpect(jsonPath("$.content[1].transactionId").value(authorizedId.toString()))
                .andExpect(jsonPath("$.content[0].maskedPan").value(org.hamcrest.Matchers.containsString("******")));

        mvc.perform(get("/api/switch/transactions").param("merchantId", merchantId).param("status", "REFUSEE")
                        .with(TestJwt.user("RESILIENCE_TESTER")))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[*].refusalCode", everyItem(is("SOLDE_INSUFFISANT"))));
    }

    @Test
    void finds_one_transaction_by_id_and_filters_by_date() throws Exception {
        mvc.perform(get("/api/switch/transactions").param("transactionId", authorizedId.toString())
                        .with(TestJwt.user("ADMIN")))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("AUTORISEE"));

        mvc.perform(get("/api/switch/transactions").param("merchantId", merchantId)
                        .param("from", Instant.now().plusSeconds(60).toString()).with(TestJwt.user("ADMIN")))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void page_size_is_bounded() throws Exception {
        mvc.perform(get("/api/switch/transactions").param("merchantId", merchantId).param("size", "1")
                        .with(TestJwt.user("ADMIN")))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get("/api/switch/transactions").param("size", "100000").with(TestJwt.user("ADMIN")))
                .andExpect(jsonPath("$.size").value(100));
    }

    @Test
    void only_the_console_roles_search_the_journal() throws Exception {
        mvc.perform(get("/api/switch/transactions").with(TestJwt.acquirer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/switch/transactions").with(TestJwt.user("MERCHANT"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/switch/transactions")).andExpect(status().isUnauthorized());
    }
}
