package com.cartati.switching.issuer;

import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.cartati.switching.config.SwitchProperties;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;

/**
 * Appel d'un émetteur protégé par émetteur (le nom de chaque instance Resilience4j = identifiant de l'émetteur) :
 * <pre>
 * Bulkhead ─► CircuitBreaker ─► TimeLimiter (5 s) ─► RestClient (connexion 1 s, lecture 5 s)
 * </pre>
 * <ul>
 *   <li>Bulkhead : un émetteur lent n'occupe au plus que N appels simultanés ; au-delà, refus immédiat
 *       (les autres émetteurs ne sont pas touchés). Placé avant le circuit : un rejet n'est pas un échec de l'émetteur.</li>
 *   <li>CircuitBreaker : trop d'échecs (timeouts, 5xx, connexion refusée) → circuit OUVERT, réponse immédiate
 *       BANQUE_INDISPONIBLE sans appeler l'émetteur ; puis DEMI-OUVERT, quelques appels d'essai, et FERMÉ
 *       s'ils réussissent. Un refus 4xx n'est pas un échec (l'émetteur répond).</li>
 *   <li>TimeLimiter : borne dure du budget B→C, quel que soit l'endroit où l'appel bloque (jeton, DNS, lecture).</li>
 * </ul>
 * Le mode panne du testeur de résilience ({@link FaultInjector}) s'insère entre le TimeLimiter et le RestClient.
 * <p>
 * Pas de Retry : dans un budget de 5 s, rejouer ne ferait que retarder la réponse ; l'incertitude est levée par
 * EN_ATTENTE + reversal (lot L10).
 */
@Component
public class ResilientIssuerGateway {

    private static final Logger log = LoggerFactory.getLogger(ResilientIssuerGateway.class);

    private final IssuerHttpClient client;
    private final FaultInjector faults;
    private final CircuitBreakerRegistry circuitBreakers;
    private final BulkheadRegistry bulkheads;
    private final TimeLimiterRegistry timeLimiters;
    private final TimeLimiterConfig timeLimiterConfig;
    private final ExecutorService executor;

    public ResilientIssuerGateway(IssuerHttpClient client, FaultInjector faults, CircuitBreakerRegistry circuitBreakers,
                                  BulkheadRegistry bulkheads, TimeLimiterRegistry timeLimiters,
                                  SwitchProperties properties,
                                  @Qualifier("issuerCallExecutor") ExecutorService executor) {
        this.client = client;
        this.faults = faults;
        this.circuitBreakers = circuitBreakers;
        this.bulkheads = bulkheads;
        this.timeLimiters = timeLimiters;
        this.timeLimiterConfig = TimeLimiterConfig.custom()
                .timeoutDuration(properties.issuerTimeout())
                .cancelRunningFuture(true)
                .build();
        this.executor = executor;
    }

    public IssuerOutcome authorize(String issuerId, IssuerAuthorizationRequest request) {
        return execute(issuerId, FaultInjector.Operation.AUTHORIZE, () -> client.authorize(issuerId, request));
    }

    public IssuerOutcome verifyOtp(String issuerId, OtpVerifyRequest request) {
        return execute(issuerId, FaultInjector.Operation.VERIFY_OTP, () -> client.verifyOtp(issuerId, request));
    }

    /** Capture (idempotente chez l'émetteur). */
    public IssuerReply<IssuerCaptureResponse> capture(String issuerId, IssuerCaptureRequest request) {
        return reply(issuerId, FaultInjector.Operation.CAPTURE, () -> client.capture(issuerId, request));
    }

    /** Remboursement (idempotent chez l'émetteur sur le refundId). */
    public IssuerReply<IssuerRefundResponse> refund(String issuerId, IssuerRefundRequest request) {
        return reply(issuerId, FaultInjector.Operation.REFUND, () -> client.refund(issuerId, request));
    }

    /** Annulation par la voie HTTP du reversal (idempotente chez l'émetteur). */
    public IssuerReply<IssuerReversalResponse> reverse(String issuerId, IssuerReversalRequest request) {
        return reply(issuerId, FaultInjector.Operation.REVERSE, () -> client.reverse(issuerId, request));
    }

    /** État du circuit d'un émetteur (console du switch, tests). */
    public CircuitBreaker.State circuitState(String issuerId) {
        return circuitBreakers.circuitBreaker(issuerId).getState();
    }

    private IssuerOutcome execute(String issuerId, FaultInjector.Operation operation,
                                  Callable<IssuerAuthorizationResponse> call) {
        if (!client.knows(issuerId)) {
            return new IssuerOutcome.Unavailable("émetteur non configuré : " + issuerId);
        }
        try {
            return new IssuerOutcome.Decided(guarded(issuerId, operation, call).call().toDecision());
        } catch (Exception e) {
            IssuerOutcome outcome = classify(unwrap(e));
            log.warn("Émetteur {} : {} (circuit {})", issuerId, outcome, circuitState(issuerId));
            return outcome;
        }
    }

    private <T> IssuerReply<T> reply(String issuerId, FaultInjector.Operation operation, Callable<T> call) {
        if (!client.knows(issuerId)) {
            return new IssuerReply.Unavailable<>("émetteur non configuré : " + issuerId);
        }
        try {
            return new IssuerReply.Success<>(guarded(issuerId, operation, call).call());
        } catch (Exception e) {
            IssuerReply<T> reply = switch (classify(unwrap(e))) {
                case IssuerOutcome.TimedOut t -> new IssuerReply.TimedOut<>(t.reason());
                case IssuerOutcome.Unavailable u -> new IssuerReply.Unavailable<>(u.reason());
                case IssuerOutcome.Rejected r -> new IssuerReply.Rejected<>(r.httpStatus(), r.code());
                case IssuerOutcome.Decided d -> throw new IllegalStateException("issue impossible : " + d);
            };
            log.warn("Émetteur {} ({}) : {} (circuit {})", issuerId, operation, reply, circuitState(issuerId));
            return reply;
        }
    }

    /** Bulkhead ─► CircuitBreaker ─► TimeLimiter ─► (mode panne) ─► appel, dans le MDC de la requête. */
    private <T> Callable<T> guarded(String issuerId, FaultInjector.Operation operation, Callable<T> call) {
        CircuitBreaker circuitBreaker = circuitBreakers.circuitBreaker(issuerId);
        Bulkhead bulkhead = bulkheads.bulkhead(issuerId);
        TimeLimiter timeLimiter = timeLimiters.timeLimiter(issuerId, timeLimiterConfig);
        // Mode panne (L11) au plus près de l'appel : la résilience réagit à la panne simulée comme à la vraie
        Callable<T> inContext = withCallerMdc(faults.inject(issuerId, operation, call));
        Callable<T> timed = TimeLimiter.decorateFutureSupplier(timeLimiter, () -> executor.submit(inContext));
        return Bulkhead.decorateCallable(bulkhead, CircuitBreaker.decorateCallable(circuitBreaker, timed));
    }

    private static IssuerOutcome classify(Throwable e) {
        if (e instanceof CallNotPermittedException) {
            return new IssuerOutcome.Unavailable("circuit ouvert");
        }
        if (e instanceof BulkheadFullException) {
            return new IssuerOutcome.Unavailable("trop d'appels simultanés (bulkhead plein)");
        }
        if (e instanceof TimeoutException) {
            return new IssuerOutcome.TimedOut("pas de réponse dans le budget");
        }
        if (e instanceof IssuerCallException call) {
            return switch (call.kind()) {
                case NOT_DELIVERED -> new IssuerOutcome.Unavailable(call.getMessage());
                case AMBIGUOUS -> new IssuerOutcome.TimedOut(call.getMessage());
                case REJECTED -> new IssuerOutcome.Rejected(call.httpStatus(), call.code());
            };
        }
        // Réponse incohérente (IllegalArgumentException de toDecision), interruption, erreur inattendue :
        // on ne sait pas ce que l'émetteur a fait, donc ambigu (jamais AUTORISEE)
        return new IssuerOutcome.TimedOut("issue inconnue : " + e.getClass().getSimpleName());
    }

    private static Throwable unwrap(Throwable e) {
        Throwable t = e;
        while (t instanceof ExecutionException && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }

    /** Le thread de l'appel reprend le MDC de la requête (transactionId dans chaque ligne de log). */
    private static <T> Callable<T> withCallerMdc(Callable<T> call) {
        Map<String, String> context = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            if (context != null) {
                MDC.setContextMap(context);
            }
            try {
                return call.call();
            } finally {
                if (previous == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(previous);
                }
            }
        };
    }
}
