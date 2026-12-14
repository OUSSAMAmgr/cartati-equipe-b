package com.cartati.switching.fraud;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.IssuerStubIntegrationTest;
import com.cartati.switching.domain.Channel;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.dto.CardData;
import com.cartati.switching.service.TransactionJournal;
import com.cartati.switching.support.Outbox;

/** Anti-fraude (CFL-36) : chaque règle refuse FRAUDE_SUSPECTEE sans appeler l'émetteur. */
class FraudIntegrationTest extends IssuerStubIntegrationTest {

    @Autowired
    private TransactionJournal journal;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private JdbcTemplate jdbc;

    /** Carte de la banque C propre à chaque test (le switch ne contrôle pas Luhn). */
    private static String newCard() {
        return "453210" + String.format("%010d", ThreadLocalRandom.current().nextLong(10_000_000_000L));
    }

    private static AuthorizationRequest request(String pan, long amount, String country) {
        return new AuthorizationRequest(UUID.randomUUID(), "BANK_A", "MERCHANT-1", "Boutique test", country, amount,
                "MAD", Channel.POS, new CardData(pan, 12, 2030, "123"), null, Instant.parse("2026-12-12T10:00:00Z"));
    }

    /** Autorise chez l'émetteur simulé puis envoie : AUTORISEE attendue si l'anti-fraude laisse passer. */
    private String authorizeAndGetStatus(AuthorizationRequest request) throws Exception {
        issuerAnswers(request.transactionId(), authorized(request.transactionId()));
        String body = authorize(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("status").asText() + " " + json.readTree(body).path("refusalCode").asText();
    }

    private static int issuerCalls() {
        return ISSUER.findAll(postRequestedFor(urlEqualTo("/api/issuer/authorizations"))).size();
    }

    @Test
    void an_unusual_amount_is_refused_journaled_and_published_without_calling_the_issuer() throws Exception {
        AuthorizationRequest request = request(newCard(), 1_000_001, "MA");

        assertThat(authorizeAndGetStatus(request)).isEqualTo("REFUSEE FRAUDE_SUSPECTEE");
        assertThat(issuerCalls()).isZero();
        SwitchTransaction tx = journal.get(request.transactionId());
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(tx.getRefusalCode()).isEqualTo(RefusalCode.FRAUDE_SUSPECTEE);
        // L'acquéreur est informé comme pour tout refus (payment.status) ; pas de reversal : rien n'est provisionné
        assertThat(Outbox.of(jdbc, request.transactionId(), "payment.status")).hasSize(1);
        assertThat(Outbox.of(jdbc, request.transactionId(), "payment.reversal")).isEmpty();

        // Doublon : même réponse rejouée, l'émetteur n'est toujours pas appelé
        authorize(request)
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"));
        assertThat(issuerCalls()).isZero();
    }

    @Test
    void more_than_20_requests_per_minute_on_one_card_are_refused() throws Exception {
        String card = newCard();
        for (int i = 0; i < 20; i++) {
            assertThat(authorizeAndGetStatus(request(card, 100, "MA"))).isEqualTo("AUTORISEE ");
        }
        assertThat(authorizeAndGetStatus(request(card, 100, "MA"))).isEqualTo("REFUSEE FRAUDE_SUSPECTEE");
        assertThat(issuerCalls()).isEqualTo(20);
        // Une autre carte n'est pas touchée
        assertThat(authorizeAndGetStatus(request(newCard(), 100, "MA"))).isEqualTo("AUTORISEE ");
    }

    @Test
    void a_replayed_request_is_not_counted_twice() throws Exception {
        String card = newCard();
        AuthorizationRequest first = request(card, 100, "MA");
        assertThat(authorizeAndGetStatus(first)).isEqualTo("AUTORISEE ");
        for (int i = 0; i < 25; i++) {
            authorize(first).andExpect(header().string("Idempotent-Replayed", "true"));
        }
        assertThat(authorizeAndGetStatus(request(card, 100, "MA"))).isEqualTo("AUTORISEE ");
    }

    @Test
    void a_card_seen_in_another_country_within_the_hour_is_refused() throws Exception {
        String card = newCard();
        assertThat(authorizeAndGetStatus(request(card, 100, "MA"))).isEqualTo("AUTORISEE ");
        assertThat(authorizeAndGetStatus(request(card, 100, "FR"))).isEqualTo("REFUSEE FRAUDE_SUSPECTEE");
        // Le fraudeur refusé ne déplace pas la carte : le porteur continue de payer au Maroc
        assertThat(authorizeAndGetStatus(request(card, 100, "MA"))).isEqualTo("AUTORISEE ");
        // Sans pays (commerçant non renseigné) : règle non applicable
        assertThat(authorizeAndGetStatus(request(card, 100, null))).isEqualTo("AUTORISEE ");
        // Une autre carte paie en France sans souci
        assertThat(authorizeAndGetStatus(request(newCard(), 100, "FR"))).isEqualTo("AUTORISEE ");
    }

    @Test
    void redis_never_holds_a_pan() throws Exception {
        String card = newCard();
        authorizeAndGetStatus(request(card, 100, "MA"));

        assertThat(redis.keys("cartati:switch:fraud:*")).isNotEmpty()
                .allSatisfy(key -> assertThat(key).doesNotContain(card).doesNotContain(card.substring(6)));
        assertThat(redis.getExpire(redis.keys("cartati:switch:fraud:velocity:*").iterator().next())).isPositive();
    }
}
