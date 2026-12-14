package com.cartati.switching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.PostgresIntegrationTest;
import com.cartati.switching.domain.IssuerDecision;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.exception.IdempotencyConflictException;
import com.cartati.switching.exception.UnknownBinException;
import com.cartati.switching.support.SwitchFixtures;
import com.cartati.switching.domain.Channel;

class AuthorizationIntakeIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private AuthorizationIntake intake;

    @Autowired
    private TransactionJournal journal;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void a_new_request_is_journaled_pending_with_a_masked_pan() {
        UUID id = UUID.randomUUID();
        AuthorizationIntake.Intake opened = intake.open(SwitchFixtures.request(id, 1250));

        assertThat(opened.fresh()).isTrue();
        assertThat(opened.transaction().getStatus()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(opened.transaction().getIssuerId()).isEqualTo("BANK_C");
        assertThat(opened.transaction().getMaskedPan()).isEqualTo("453210******0010");
    }

    @Test
    void the_same_request_twice_is_replayed_with_the_stored_decision() {
        UUID id = UUID.randomUUID();
        intake.open(SwitchFixtures.request(id, 1250));
        journal.recordDecision(id, IssuerDecision.authorized("A1B2C3"), 15);

        AuthorizationIntake.Intake again = intake.open(SwitchFixtures.request(id, 1250));
        assertThat(again.fresh()).isFalse();
        assertThat(again.transaction().getStatus()).isEqualTo(TransactionStatus.AUTORISEE);
        assertThat(again.transaction().getAuthorizationCode()).isEqualTo("A1B2C3");
    }

    @Test
    void the_same_transaction_id_with_another_amount_is_an_idempotency_conflict() {
        UUID id = UUID.randomUUID();
        intake.open(SwitchFixtures.request(id, 1250));
        assertThatThrownBy(() -> intake.open(SwitchFixtures.request(id, 9999)))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThat(journal.get(id).getAmount()).isEqualTo(1250);
    }

    @Test
    void an_unknown_bin_is_refused_before_anything_is_journaled() {
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> intake.open(SwitchFixtures.request(id, 1250, SwitchFixtures.UNKNOWN_BIN_PAN,
                Channel.POS))).isInstanceOf(UnknownBinException.class);
        assertThat(journal.find(id)).isEmpty();
    }

    @Test
    void the_full_pan_and_the_cvv_never_reach_the_journal() {
        UUID id = UUID.randomUUID();
        intake.open(SwitchFixtures.request(id, 1250));
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM transactions WHERE transaction_id = ?", id);
        String allColumns = row.values().toString();
        assertThat(allColumns).doesNotContain(SwitchFixtures.BANK_C_PAN).contains("453210******0010");
        assertThat(row.keySet()).noneMatch(column -> column.contains("cvv") || column.equals("pan"));
    }

    @Test
    void sixteen_simultaneous_copies_of_a_request_open_a_single_journal_entry() throws Exception {
        UUID id = UUID.randomUUID();
        AuthorizationRequest request = SwitchFixtures.request(id, 1250);
        int threads = 16;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<AuthorizationIntake.Intake>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return intake.open(request);
                }));
            }
            start.countDown();
            int fresh = 0;
            for (Future<AuthorizationIntake.Intake> result : results) {
                if (result.get(30, TimeUnit.SECONDS).fresh()) {
                    fresh++;
                }
            }
            // Une seule copie part chez l'émetteur ; les 15 autres rejouent l'entrée gagnante
            assertThat(fresh).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions WHERE transaction_id = ?",
                    Long.class, id)).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }
}
