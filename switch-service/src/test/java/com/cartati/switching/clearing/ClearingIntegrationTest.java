package com.cartati.switching.clearing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.cartati.commons.kafka.CartatiTopics;
import com.cartati.switching.PostgresIntegrationTest;
import com.cartati.switching.support.Contracts;
import com.cartati.switching.support.Outbox;
import com.cartati.switching.support.TestJwt;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Compensation de bout en bout dans le switch : journal PostgreSQL → job Spring Batch → fichier CSV, totaux,
 * empreinte, événement clearing.file.ready dans l'outbox. Chaque test travaille sur sa propre journée passée
 * (les autres tests capturent « aujourd'hui »).
 */
class ClearingIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private ClearingService clearing;

    // ---- Journal écrit directement (états finaux d'autorisations, captures et remboursements) ----

    private UUID journal(String issuerId, String status, long amount, Instant capturedAt, long captured) {
        UUID id = UUID.randomUUID();
        Instant created = capturedAt != null ? capturedAt.minusSeconds(60) : Instant.parse("2025-01-01T00:00:00Z");
        jdbc.update("""
                INSERT INTO transactions (transaction_id, acquirer_id, merchant_id, merchant_country, channel, amount,
                    currency, masked_pan, issuer_id, request_hash, status, authorization_code, captured_amount,
                    refunded_amount, reversal_status, requested_at, created_at, updated_at, version, captured_at)
                VALUES (?, 'BANK_A', 'M-0000000001', 'MA', 'POS', ?, 'MAD', '453210******0010', ?, 'h', ?, 'AUT001',
                    ?, 0, 'NONE', ?, ?, ?, 0, ?)""",
                id, amount, issuerId, status, captured, utc(created), utc(created), utc(created), utc(capturedAt));
        return id;
    }

    private UUID captured(String issuerId, long amount, Instant capturedAt) {
        return journal(issuerId, "CAPTUREE", amount, capturedAt, amount);
    }

    private UUID refund(UUID transactionId, long amount, Instant refundedAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO refunds (refund_id, transaction_id, amount, refunded_total, status_after, refunded_at, "
                + "created_at) VALUES (?, ?, ?, ?, 'CAPTUREE', ?, ?)", id, transactionId, amount, amount,
                utc(refundedAt), utc(refundedAt));
        return id;
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private ResultActions run(String body, org.springframework.test.web.servlet.request.RequestPostProcessor who)
            throws Exception {
        return mvc.perform(post("/api/switch/clearing/files").with(who)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode runDay(LocalDate day) throws Exception {
        MvcResult result = run("{\"businessDate\":\"" + day + "\",\"issuerId\":\"BANK_C\"}", TestJwt.user("ADMIN"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode files = json.readTree(result.getResponse().getContentAsString());
        assertThat(files).hasSize(1);
        return files.get(0);
    }

    private String content(String fileId) throws Exception {
        return mvc.perform(get("/api/switch/clearing/files/" + fileId + "/content").with(TestJwt.acquirer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void a_manual_run_writes_the_captures_and_refunds_of_the_day_with_control_totals_and_announces_the_file()
            throws Exception {
        LocalDate day = LocalDate.parse("2025-03-10");
        UUID morning = captured("BANK_C", 1250, Instant.parse("2025-03-10T10:00:00Z"));
        // Pile à la coupure de la veille : premier instant de la journée
        UUID atCutoff = captured("BANK_C", 3000, Instant.parse("2025-03-09T23:00:00Z"));
        UUID refundToday = refund(atCutoff, 1000, Instant.parse("2025-03-10T12:00:00Z"));
        UUID olderCapture = captured("BANK_C", 900, Instant.parse("2025-03-08T09:00:00Z"));
        UUID refundOfOlder = refund(olderCapture, 500, Instant.parse("2025-03-10T09:00:00Z"));
        captured("BANK_C", 7000, Instant.parse("2025-03-10T23:00:00Z"));        // lendemain
        captured("BANK_X", 8000, Instant.parse("2025-03-10T11:00:00Z"));        // autre émetteur
        journal("BANK_C", "AUTORISEE", 6000, null, 0);                          // jamais capturée

        JsonNode file = runDay(day);

        String fileId = file.get("fileId").asText();
        assertThat(file.get("issuerId").asText()).isEqualTo("BANK_C");
        assertThat(file.get("sequence").asInt()).isEqualTo(1);
        assertThat(file.get("trigger").asText()).isEqualTo("MANUAL");
        assertThat(file.get("periodStart").asText()).isEqualTo("2025-03-09T23:00:00Z");
        assertThat(file.get("periodEnd").asText()).isEqualTo("2025-03-10T23:00:00Z");
        assertThat(file.get("lineCount").asInt()).isEqualTo(4);
        assertThat(file.get("captureCount").asInt()).isEqualTo(2);
        assertThat(file.get("captureTotal").asLong()).isEqualTo(4250);
        assertThat(file.get("refundCount").asInt()).isEqualTo(2);
        assertThat(file.get("refundTotal").asLong()).isEqualTo(1500);
        assertThat(file.get("netAmount").asLong()).isEqualTo(2750);

        String csv = content(fileId);
        List<String> lines = csv.lines().toList();
        assertThat(lines.get(0)).startsWith("H;" + fileId + ";BANK_C;2025-03-10;1;2025-03-09T23:00:00Z;"
                + "2025-03-10T23:00:00Z;");
        assertThat(lines.subList(1, 5)).containsExactly(
                "D;CAPTURE;" + atCutoff + ";;BANK_A;M-0000000001;453210******0010;3000;MAD;2025-03-09T23:00:00Z;AUT001",
                "D;REFUND;" + olderCapture + ";" + refundOfOlder
                        + ";BANK_A;M-0000000001;453210******0010;500;MAD;2025-03-10T09:00:00Z;AUT001",
                "D;CAPTURE;" + morning + ";;BANK_A;M-0000000001;453210******0010;1250;MAD;2025-03-10T10:00:00Z;AUT001",
                "D;REFUND;" + atCutoff + ";" + refundToday
                        + ";BANK_A;M-0000000001;453210******0010;1000;MAD;2025-03-10T12:00:00Z;AUT001");
        assertThat(lines.get(5)).isEqualTo("T;4;2;4250;2;1500;2750");
        assertThat(file.get("checksum").asText()).isEqualTo(ClearingCsv.sha256(csv));

        List<Outbox.Row> events = Outbox.of(jdbc, UUID.fromString(fileId), CartatiTopics.CLEARING_FILE_READY);
        assertThat(events).hasSize(1);
        assertThat(events.get(0).key()).isEqualTo(fileId);
        Contracts.assertValidEvent(CartatiTopics.CLEARING_FILE_READY, events.get(0).payload());
        JsonNode event = json.readTree(events.get(0).payload());
        assertThat(event.get("checksum").asText()).isEqualTo(file.get("checksum").asText());
        assertThat(event.get("netAmount").asLong()).isEqualTo(2750);
        assertThat(event.get("contentPath").asText()).isEqualTo("/api/switch/clearing/files/" + fileId + "/content");
        assertThat(event.get("businessDate").asText()).isEqualTo("2025-03-10");
    }

    @Test
    void running_the_same_day_again_gives_the_next_sequence_and_the_list_shows_the_latest_first() throws Exception {
        LocalDate day = LocalDate.parse("2025-03-11");
        captured("BANK_C", 1000, Instant.parse("2025-03-11T08:00:00Z"));
        JsonNode first = runDay(day);
        captured("BANK_C", 2000, Instant.parse("2025-03-11T09:00:00Z"));    // arrivée tardive au journal

        JsonNode second = runDay(day);

        assertThat(second.get("sequence").asInt()).isEqualTo(2);
        assertThat(second.get("captureTotal").asLong()).isEqualTo(3000);
        assertThat(first.get("captureTotal").asLong()).isEqualTo(1000);
        mvc.perform(get("/api/switch/clearing/files").param("businessDate", "2025-03-11").with(TestJwt.acquirer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].fileId").value(second.get("fileId").asText()))
                .andExpect(jsonPath("$[1].fileId").value(first.get("fileId").asText()));
        mvc.perform(get("/api/switch/clearing/files/" + first.get("fileId").asText()).with(TestJwt.user("RESILIENCE_TESTER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checksum").value(first.get("checksum").asText()));
    }

    @Test
    void the_nightly_batch_launched_by_two_replicas_at_once_produces_a_single_file_per_issuer() throws Exception {
        LocalDate day = LocalDate.parse("2025-03-12");
        captured("BANK_C", 1500, Instant.parse("2025-03-12T08:00:00Z"));
        int replicas = 4;
        ExecutorService pool = Executors.newFixedThreadPool(replicas);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<List<ClearingFile>>> runs = new ArrayList<>();
        try {
            for (int i = 0; i < replicas; i++) {
                runs.add(pool.submit(() -> {
                    start.await();
                    return clearing.run(day, null, ClearingTrigger.SCHEDULED);
                }));
            }
            start.countDown();
            int produced = 0;
            for (Future<List<ClearingFile>> run : runs) {
                produced += run.get(60, TimeUnit.SECONDS).size();
            }
            assertThat(produced).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(clearing.run(day, null, ClearingTrigger.SCHEDULED)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM clearing_files WHERE business_date = ? AND status = 'READY'",
                Integer.class, day)).isEqualTo(1);
        // La console peut toujours produire une nouvelle version de la journée
        assertThat(runDay(day).get("sequence").asInt()).isEqualTo(2);
    }

    @Test
    void a_day_without_operations_still_gives_a_file_with_zero_totals() throws Exception {
        JsonNode file = runDay(LocalDate.parse("2025-03-13"));

        assertThat(file.get("lineCount").asInt()).isZero();
        assertThat(file.get("netAmount").asLong()).isZero();
        assertThat(content(file.get("fileId").asText()).lines()).hasSize(2).last().isEqualTo("T;0;0;0;0;0;0");
    }

    @Test
    void without_a_date_the_running_day_is_covered_up_to_now() throws Exception {
        // L'horloge du service est à la microseconde (ClockConfig) : borne basse tronquée de même
        Instant before = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        MvcResult result = run("{}", TestJwt.user("RESILIENCE_TESTER")).andExpect(status().isCreated()).andReturn();
        JsonNode file = json.readTree(result.getResponse().getContentAsString()).get(0);

        Instant start = Instant.parse(file.get("periodStart").asText());
        Instant end = Instant.parse(file.get("periodEnd").asText());
        assertThat(end).isBetween(before, Instant.now());
        assertThat(start).isBefore(end).isAfter(end.minusSeconds(24 * 3600 + 1));
    }

    @Test
    void a_day_not_yet_started_or_an_unknown_issuer_is_refused() throws Exception {
        String tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(2).toString();
        run("{\"businessDate\":\"" + tomorrow + "\"}", TestJwt.user("ADMIN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DATE_COMPENSATION_INVALIDE"));
        run("{\"businessDate\":\"2025-03-14\",\"issuerId\":\"BANK_Z\"}", TestJwt.user("ADMIN"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("EMETTEUR_INCONNU"));
        run("{\"businessDate\":12.5}", TestJwt.user("ADMIN")).andExpect(status().isBadRequest());
    }

    @Test
    void only_admin_and_resilience_tester_produce_files_and_services_only_read_them() throws Exception {
        run("{\"businessDate\":\"2025-03-15\"}", TestJwt.user("MERCHANT")).andExpect(status().isForbidden());
        run("{\"businessDate\":\"2025-03-15\"}", TestJwt.acquirer()).andExpect(status().isForbidden());
        mvc.perform(get("/api/switch/clearing/files").with(TestJwt.user("CLIENT"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/switch/clearing/files")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/switch/clearing/files").with(TestJwt.user("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    void an_unknown_file_is_not_found() throws Exception {
        mvc.perform(get("/api/switch/clearing/files/" + UUID.randomUUID()).with(TestJwt.user("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FICHIER_INCONNU"));
        mvc.perform(get("/api/switch/clearing/files/" + UUID.randomUUID() + "/content").with(TestJwt.acquirer())
                        .accept("text/csv", "application/problem+json"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FICHIER_INCONNU"));
    }
}
