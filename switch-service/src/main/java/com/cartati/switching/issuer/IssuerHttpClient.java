package com.cartati.switching.issuer;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.loadbalancer.DeferringLoadBalancerInterceptor;
import org.springframework.http.ProblemDetail;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.cartati.commons.security.ServiceTokenInterceptor;
import com.cartati.commons.web.TransactionContext;
import com.cartati.switching.config.SwitchProperties;

/**
 * Appels HTTP synchrones vers les émetteurs (un RestClient par émetteur, contrat issuer.yaml). Timeouts de
 * connexion et de lecture sur chaque appel ; jeton de service (client credentials) ; {@code X-Transaction-Id}
 * et {@code Idempotency-Key} posés explicitement (l'appel tourne dans un autre thread que la requête : le MDC
 * n'y est pas forcément). Chaque échec est classé ({@link IssuerCallException.Kind}) ; la résilience
 * (TimeLimiter, CircuitBreaker, Bulkhead) est ajoutée par {@link ResilientIssuerGateway}.
 */
@Component
public class IssuerHttpClient {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final String LB_SCHEME = "lb";
    private static final Logger log = LoggerFactory.getLogger(IssuerHttpClient.class);

    private final Map<String, RestClient> clients = new HashMap<>();

    public IssuerHttpClient(SwitchProperties properties,
                            ObjectProvider<RestClient.Builder> builders,
                            ObjectProvider<ServiceTokenInterceptor> serviceToken,
                            ObjectProvider<DeferringLoadBalancerInterceptor> loadBalancer) {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.issuerConnectTimeout())
                .build();
        properties.issuers().forEach((issuerId, issuer) -> {
            JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
            factory.setReadTimeout(properties.issuerTimeout());
            // Builder de Spring Boot (prototype) : convertisseurs Jackson stricts de cartati-commons
            RestClient.Builder builder = builders.getObject().requestFactory(factory);
            serviceToken.ifAvailable(builder::requestInterceptor);
            URI uri = URI.create(issuer.baseUrl());
            if (LB_SCHEME.equals(uri.getScheme())) {
                // lb://issuer-service : instance choisie dans Eureka par Spring Cloud LoadBalancer
                builder.requestInterceptor(loadBalancer.getObject()).baseUrl("http://" + uri.getAuthority());
            } else {
                builder.baseUrl(issuer.baseUrl());
            }
            clients.put(issuerId, builder.build());
        });
    }

    public boolean knows(String issuerId) {
        return clients.containsKey(issuerId);
    }

    /** {@code POST /api/issuer/authorizations}. */
    public IssuerAuthorizationResponse authorize(String issuerId, IssuerAuthorizationRequest request) {
        UUID id = request.transactionId();
        return call(issuerId, id, () -> client(issuerId).post().uri("/api/issuer/authorizations")
                .header(TransactionContext.HEADER, id.toString())
                .header(IDEMPOTENCY_KEY, id.toString())
                .body(request)
                .retrieve()
                .body(IssuerAuthorizationResponse.class), IssuerAuthorizationResponse::transactionId,
                r -> r.status() != null);
    }

    /** {@code POST /api/issuer/otp/verify}. */
    public IssuerAuthorizationResponse verifyOtp(String issuerId, OtpVerifyRequest request) {
        UUID id = request.transactionId();
        return call(issuerId, id, () -> client(issuerId).post().uri("/api/issuer/otp/verify")
                .header(TransactionContext.HEADER, id.toString())
                .body(request)
                .retrieve()
                .body(IssuerAuthorizationResponse.class), IssuerAuthorizationResponse::transactionId,
                r -> r.status() != null);
    }

    /** {@code POST /api/issuer/captures} (idempotent sur transactionId). */
    public IssuerCaptureResponse capture(String issuerId, IssuerCaptureRequest request) {
        UUID id = request.transactionId();
        return call(issuerId, id, () -> client(issuerId).post().uri("/api/issuer/captures")
                .header(TransactionContext.HEADER, id.toString())
                .header(IDEMPOTENCY_KEY, id.toString())
                .body(request)
                .retrieve()
                .body(IssuerCaptureResponse.class), IssuerCaptureResponse::transactionId,
                r -> r.status() != null && r.capturedAmount() != null);
    }

    /** {@code POST /api/issuer/refunds} (idempotent sur refundId, en-tête Idempotency-Key). */
    public IssuerRefundResponse refund(String issuerId, IssuerRefundRequest request) {
        UUID id = request.transactionId();
        return call(issuerId, id, () -> client(issuerId).post().uri("/api/issuer/refunds")
                .header(TransactionContext.HEADER, id.toString())
                .header(IDEMPOTENCY_KEY, request.refundId().toString())
                .body(request)
                .retrieve()
                .body(IssuerRefundResponse.class), IssuerRefundResponse::transactionId,
                r -> request.refundId().equals(r.refundId()) && r.status() != null && r.refundedTotal() != null
                        && r.amount() != null);
    }

    /** {@code POST /api/issuer/reversals}, voie HTTP synchrone (annulation commerçant ; idempotent). */
    public IssuerReversalResponse reverse(String issuerId, IssuerReversalRequest request) {
        UUID id = request.transactionId();
        return call(issuerId, id, () -> client(issuerId).post().uri("/api/issuer/reversals")
                .header(TransactionContext.HEADER, id.toString())
                .header(IDEMPOTENCY_KEY, id.toString())
                .body(request)
                .retrieve()
                .body(IssuerReversalResponse.class), IssuerReversalResponse::transactionId,
                r -> r.status() != null && r.result() != null);
    }

    private RestClient client(String issuerId) {
        RestClient client = clients.get(issuerId);
        if (client == null) {
            throw new IssuerCallException(IssuerCallException.Kind.NOT_DELIVERED, 0, null,
                    "Émetteur non configuré : " + issuerId, null);
        }
        return client;
    }

    private static <T> T call(String issuerId, UUID transactionId, Supplier<T> exchange, Function<T, UUID> idOf,
                              Predicate<T> complete) {
        T response;
        try {
            response = exchange.get();
        } catch (IssuerCallException e) {
            throw e;
        } catch (RestClientResponseException e) {
            throw classify(issuerId, e);
        } catch (ResourceAccessException e) {
            throw classify(issuerId, e);
        } catch (RestClientException e) {
            // Réponse reçue mais illisible : l'émetteur a peut-être décidé
            throw new IssuerCallException(IssuerCallException.Kind.AMBIGUOUS, 0, null,
                    "Réponse illisible de " + issuerId, e);
        } catch (IllegalStateException e) {
            // Levée avant l'envoi (ex. aucune instance de l'émetteur dans Eureka)
            throw new IssuerCallException(IssuerCallException.Kind.NOT_DELIVERED, 0, null,
                    "Émetteur " + issuerId + " injoignable : " + e.getMessage(), e);
        }
        if (response == null || !transactionId.equals(idOf.apply(response)) || !complete.test(response)) {
            throw new IssuerCallException(IssuerCallException.Kind.AMBIGUOUS, 200, null,
                    "Réponse incohérente de " + issuerId, null);
        }
        return response;
    }

    private static IssuerCallException classify(String issuerId, RestClientResponseException e) {
        int status = e.getStatusCode().value();
        if (status >= 500) {
            // Erreur de l'émetteur : sa transaction a été annulée, rien n'est provisionné
            return new IssuerCallException(IssuerCallException.Kind.NOT_DELIVERED, status, null,
                    "Émetteur " + issuerId + " en erreur " + status, e);
        }
        String code = problemCode(e);
        log.warn("Émetteur {} : refus {} {}", issuerId, status, code);
        return new IssuerCallException(IssuerCallException.Kind.REJECTED, status, code,
                "Émetteur " + issuerId + " : " + status + " " + code, e);
    }

    private static IssuerCallException classify(String issuerId, ResourceAccessException e) {
        boolean notSent = hasCause(e, ConnectException.class) || hasCause(e, HttpConnectTimeoutException.class)
                || hasCause(e, UnknownHostException.class) || hasCause(e, NoRouteToHostException.class);
        IssuerCallException.Kind kind = notSent ? IssuerCallException.Kind.NOT_DELIVERED
                : IssuerCallException.Kind.AMBIGUOUS;
        return new IssuerCallException(kind, 0, null, "Émetteur " + issuerId + " : " + e.getMessage(), e);
    }

    private static String problemCode(RestClientResponseException e) {
        try {
            ProblemDetail problem = e.getResponseBodyAs(ProblemDetail.class);
            Object code = problem == null || problem.getProperties() == null ? null : problem.getProperties().get("code");
            return code == null ? null : code.toString();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static boolean hasCause(Throwable e, Class<? extends Throwable> type) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }
}
