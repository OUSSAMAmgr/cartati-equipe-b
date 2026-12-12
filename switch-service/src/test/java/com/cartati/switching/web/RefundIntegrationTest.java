package com.cartati.switching.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.repository.SwitchRefundRepository;
import com.cartati.switching.repository.SwitchTransactionRepository;
import com.github.tomakehurst.wiremock.http.Fault;

/** Remboursements relayés à l'émetteur ; le cumul et le statut de l'émetteur font foi dans le journal. */
class RefundIntegrationTest extends IssuerStubIntegrationTest {

    @Autowired
    private SwitchTransactionRepository transactions;
    @Autowired
    private SwitchRefundRepository refunds;

    @Test
    void partial_then_final_refunds_are_relayed_and_journaled() throws Exception {
        UUID tx = capturedTransaction();
        UUID first = UUID.randomUUID();
        UUID last = UUID.randomUUID();
        issuerRefunds(first, refunded(first, tx, 250, 250, "CAPTUREE"));
        issuerRefunds(last, refunded(last, tx, 1000, 1250, "REMBOURSEE"));

        refund(first, tx, 250).andExpect(status().isOk())
                .andExpect(header().string("X-Transaction-Id", tx.toString()))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.refundId").value(first.toString()))
                .andExpect(jsonPath("$.refundedTotal").value(250))
                .andExpect(jsonPath("$.status").value("CAPTUREE"));
        assertThat(transactions.findById(tx).orElseThrow().getRefundedAmount()).isEqualTo(250);

        refund(last, tx, 1000).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REMBOURSEE"));

        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/refunds"))
                .withHeader("X-Transaction-Id", equalTo(tx.toString()))
                .withHeader("Idempotency-Key", equalTo(first.toString()))
                .withRequestBody(equalToJson("{\"refundId\":\"" + first + "\",\"transactionId\":\"" + tx
                        + "\",\"amount\":250}")));
        var journaled = transactions.findById(tx).orElseThrow();
        assertThat(journaled.getStatus()).isEqualTo(TransactionStatus.REMBOURSEE);
        assertThat(journaled.getRefundedAmount()).isEqualTo(1250);
        assertThat(refunds.findById(last).orElseThrow().getRefundedTotal()).isEqualTo(1250);
    }

    @Test
    void a_confirmed_refund_is_replayed_without_calling_the_issuer_and_a_different_one_is_a_conflict() throws Exception {
        UUID tx = capturedTransaction();
        UUID refundId = UUID.randomUUID();
        issuerRefunds(refundId, refunded(refundId, tx, 500, 500, "CAPTUREE"));
        refund(refundId, tx, 500).andExpect(status().isOk());

        refund(refundId, tx, 500).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.refundedTotal").value(500));
        refund(refundId, tx, 400).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        ISSUER.verify(1, postRequestedFor(urlEqualTo("/api/issuer/refunds")));
    }

    @Test
    void only_a_captured_transaction_is_refunded_and_never_beyond_its_capture() throws Exception {
        UUID authorized = authorizedTransaction();
        refund(UUID.randomUUID(), authorized, 100).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSITION_INTERDITE"));
        UUID tx = capturedTransaction();
        refund(UUID.randomUUID(), tx, 1251).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REMBOURSEMENT_EXCESSIF"));
        ISSUER.verify(0, postRequestedFor(urlEqualTo("/api/issuer/refunds")));

        UUID excessive = UUID.randomUUID();
        issuerRefunds(excessive, problem(422, "REMBOURSEMENT_EXCESSIF"));
        refund(excessive, tx, 1000).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REMBOURSEMENT_EXCESSIF"));
        assertThat(transactions.findById(tx).orElseThrow().getRefundedAmount()).isZero();
    }

    @Test
    void an_unreachable_issuer_is_a_503_and_the_same_refund_can_be_asked_again() throws Exception {
        UUID tx = capturedTransaction();
        UUID refundId = UUID.randomUUID();
        issuerRefunds(refundId, aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));
        refund(refundId, tx, 300).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BANQUE_INDISPONIBLE"));
        assertThat(refunds.findById(refundId)).isEmpty();

        issuerRefunds(refundId, refunded(refundId, tx, 300, 300, "CAPTUREE"));
        refund(refundId, tx, 300).andExpect(status().isOk()).andExpect(jsonPath("$.refundedTotal").value(300));
    }

    @Test
    void simultaneous_refunds_of_one_transaction_are_all_journaled() throws Exception {
        UUID tx = capturedTransaction();
        List<UUID> ids = new ArrayList<>();
        // Profil de test : bulkhead de 2 appels simultanés vers l'émetteur
        for (int i = 1; i <= 2; i++) {
            UUID refundId = UUID.randomUUID();
            ids.add(refundId);
            issuerRefunds(refundId, refunded(refundId, tx, 100, 100L * i, "CAPTUREE"));
        }
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (UUID refundId : ids) {
                results.add(pool.submit(() -> {
                    start.await();
                    return refund(refundId, tx, 100).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get(20, TimeUnit.SECONDS)).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(refunds.findAllById(ids)).hasSize(2);
        assertThat(transactions.findById(tx).orElseThrow().getRefundedAmount()).isEqualTo(200);
    }
}
