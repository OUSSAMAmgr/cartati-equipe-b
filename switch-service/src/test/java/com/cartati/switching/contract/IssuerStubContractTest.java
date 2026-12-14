package com.cartati.switching.contract;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.switching.support.Contracts;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import com.github.tomakehurst.wiremock.stubbing.StubMapping;

/**
 * Les stubs de l'émetteur utilisés en développement local ({@code infra/wiremock/issuer-service}) respectent
 * {@code issuer.yaml} épinglé. Chaque mapping est servi au moins une fois, avec le même moteur de gabarits que
 * le conteneur WireMock ({@code --global-response-templating}).
 */
class IssuerStubContractTest {

    private static final Path STUBS = Path.of("../infra/wiremock/issuer-service");
    private static final OpenApiInteractionValidator ISSUER_SPEC = Contracts.validator("issuer.yaml");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    private static WireMockServer stub;

    @BeforeAll
    static void start() {
        stub = new WireMockServer(options().dynamicPort().usingFilesUnderDirectory(STUBS.toString())
                .globalTemplating(true));
        stub.start();
    }

    @AfterAll
    static void stop() {
        stub.stop();
    }

    @Test
    void every_issuer_stub_answers_as_the_contract_says() throws Exception {
        // 0005 répond en 7 s (au-delà du TimeLimiter du switch) : lancé en premier, en parallèle des autres
        CompletableFuture<HttpResponse<String>> late = HTTP.sendAsync(authorize("4532100000000005", UUID.randomUUID()),
                HttpResponse.BodyHandlers.ofString());
        for (String pan : List.of("4532100000000015", "4532100000000002", "4532100000000003", "4532100000000006")) {
            send(authorize(pan, UUID.randomUUID()));
        }
        UUID otpTx = UUID.randomUUID();
        send(authorize("4532100000000004", otpTx));
        send(post("/api/issuer/otp/challenge", otpTx, false, "{\"transactionId\":\"" + otpTx + "\"}"));
        send(post("/api/issuer/otp/verify", otpTx, false, "{\"transactionId\":\"" + otpTx + "\",\"otp\":\"123456\"}"));
        send(post("/api/issuer/otp/verify", otpTx, false, "{\"transactionId\":\"" + otpTx + "\",\"otp\":\"654321\"}"));
        UUID reversed = UUID.randomUUID();
        send(post("/api/issuer/reversals", reversed, true, "{\"transactionId\":\"" + reversed + "\","
                + "\"reason\":\"ISSUER_TIMEOUT\",\"amount\":1250,\"requestedAt\":\"2026-12-12T10:00:05Z\"}"));
        send(post("/api/issuer/refunds", reversed, false, "{\"refundId\":\"" + UUID.randomUUID()
                + "\",\"transactionId\":\"" + reversed + "\",\"amount\":500}"));
        send(post("/api/issuer/captures", reversed, true, "{\"transactionId\":\"" + reversed + "\",\"amount\":1250}"));
        send(HttpRequest.newBuilder(uri("/api/issuer/authorizations/" + otpTx)).GET()
                .header("Accept", "application/json").build());
        assertThat(late.get().statusCode()).isEqualTo(200);

        List<ServeEvent> served = stub.getAllServeEvents();
        for (ServeEvent event : served) {
            String what = "stub « " + (event.getStubMapping() == null ? "aucun" : event.getStubMapping().getName())
                    + " » pour " + event.getRequest().getMethod() + " " + event.getRequest().getUrl();
            assertThat(event.getWasMatched()).as("%s : aucune correspondance", what).isTrue();
            Contracts.assertValid(what, ISSUER_SPEC.validate(Contracts.toRequest(event.getRequest()),
                    Contracts.toResponse(event.getResponse())));
        }

        Set<String> used = served.stream().map(e -> e.getStubMapping().getName()).collect(Collectors.toSet());
        Set<String> all = stub.getStubMappings().stream().map(StubMapping::getName).collect(Collectors.toSet());
        assertThat(used).as("chaque stub de l'émetteur doit être couvert par ce test")
                .containsExactlyInAnyOrderElementsOf(all);
    }

    /** Demande telle que le switch l'envoie (validée elle aussi contre issuer.yaml). */
    private static HttpRequest authorize(String pan, UUID tx) {
        return post("/api/issuer/authorizations", tx, true, "{\"transactionId\":\"" + tx + "\",\"amount\":1250,"
                + "\"currency\":\"MAD\",\"channel\":\"ECOMMERCE\",\"merchantId\":\"M-STUBTEST01\","
                + "\"merchantName\":\"Boutique\",\"merchantCountry\":\"MA\",\"card\":{\"pan\":\"" + pan + "\","
                + "\"expiryMonth\":12,\"expiryYear\":2030,\"cvv\":\"123\"},\"tokenized\":false,"
                + "\"requestedAt\":\"2026-12-12T10:00:00Z\"}");
    }

    private static HttpRequest post(String path, UUID tx, boolean idempotent, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .header("X-Transaction-Id", tx.toString());
        if (idempotent) {
            builder.header("Idempotency-Key", tx.toString());
        }
        return builder.POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static void send(HttpRequest request) throws Exception {
        HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static URI uri(String path) {
        return URI.create(stub.baseUrl() + path);
    }
}
