package com.cartati.switching.token;

import java.net.URI;
import java.net.http.HttpClient;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.loadbalancer.DeferringLoadBalancerInterceptor;
import org.springframework.http.ProblemDetail;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.cartati.commons.security.ServiceTokenInterceptor;
import com.cartati.commons.web.TransactionContext;
import com.cartati.switching.config.SwitchProperties;
import com.cartati.switching.dto.WalletData;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;

/**
 * {@code POST /api/token/detokenize} (contrat token.yaml), jeton de service du switch. Budget 1 s (timeout de
 * lecture), connexion 0,5 s, circuit breaker {@code token-service} : un token-service en panne répond tout de
 * suite BANQUE_INDISPONIBLE au lieu de faire attendre chaque paiement WALLET.
 * <p>
 * Pas de Retry : la détokenisation consomme le cryptogramme (une réponse perdue ne se rejoue pas sans risque de
 * refus « rejeu ») ; un échec refuse le paiement sans débit, le porteur génère un nouveau QR.
 * Seules les pannes comptent comme échecs du circuit : un refus 4xx prouve que le service répond.
 */
@Component
public class TokenServiceClient {

    static final String CIRCUIT = "token-service";
    private static final String LB_SCHEME = "lb";
    private static final Logger log = LoggerFactory.getLogger(TokenServiceClient.class);

    private final RestClient client;
    private final CircuitBreaker circuit;

    public TokenServiceClient(SwitchProperties properties,
                              ObjectProvider<RestClient.Builder> builders,
                              ObjectProvider<ServiceTokenInterceptor> serviceToken,
                              ObjectProvider<DeferringLoadBalancerInterceptor> loadBalancer,
                              CircuitBreakerRegistry circuitBreakers) {
        SwitchProperties.TokenService config = properties.tokenService();
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(config.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(config.timeout());
        RestClient.Builder builder = builders.getObject().requestFactory(factory);
        serviceToken.ifAvailable(builder::requestInterceptor);
        URI uri = URI.create(config.baseUrl());
        if (LB_SCHEME.equals(uri.getScheme())) {
            builder.requestInterceptor(loadBalancer.getObject()).baseUrl("http://" + uri.getAuthority());
        } else {
            builder.baseUrl(config.baseUrl());
        }
        this.client = builder.build();
        this.circuit = circuitBreakers.circuitBreaker(CIRCUIT, CircuitBreakerConfig.from(circuitBreakers.getDefaultConfig())
                .recordException(e -> e instanceof TokenServiceDownException)
                .build());
    }

    public Detokenization detokenize(java.util.UUID transactionId, long amount, WalletData wallet) {
        DetokenizeRequest request = new DetokenizeRequest(transactionId, wallet.token(), wallet.cryptogram(),
                wallet.atc(), amount);
        try {
            return circuit.executeSupplier(() -> call(request));
        } catch (CallNotPermittedException open) {
            log.warn("Circuit {} ouvert : paiement WALLET refusé sans appel", CIRCUIT);
            return new Detokenization.Unavailable("circuit ouvert");
        } catch (TokenServiceDownException down) {
            log.warn("Token-service indisponible : {}", down.getMessage());
            return new Detokenization.Unavailable(down.getMessage());
        }
    }

    private Detokenization call(DetokenizeRequest request) {
        DetokenizeResponse response;
        try {
            response = client.post().uri("/api/token/detokenize")
                    .header(TransactionContext.HEADER, request.transactionId().toString())
                    .body(request)
                    .retrieve()
                    .body(DetokenizeResponse.class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 422 || status == 404) {
                String code = problemCode(e);
                log.warn("Token-service : détokenisation refusée ({} {})", status, code);
                return new Detokenization.Refused(code == null ? "CRYPTOGRAMME_INVALIDE" : code);
            }
            // 5xx, ou 400/401/403 (erreur de configuration du switch) : rien n'a été consommé, pas un refus du porteur
            throw new TokenServiceDownException("réponse " + status + " " + problemCode(e), e);
        } catch (RestClientException | IllegalStateException e) {
            // Connexion refusée, délai dépassé (1 s), réponse illisible, aucune instance dans Eureka
            throw new TokenServiceDownException(e.getClass().getSimpleName() + " : " + e.getMessage(), e);
        }
        if (response == null || response.card() == null || response.card().pan() == null
                || !request.transactionId().equals(response.transactionId())) {
            throw new TokenServiceDownException("réponse incohérente", null);
        }
        return new Detokenization.Accepted(response.card());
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

    /** Panne du token-service (comptée par le circuit breaker). */
    static final class TokenServiceDownException extends RuntimeException {
        TokenServiceDownException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
