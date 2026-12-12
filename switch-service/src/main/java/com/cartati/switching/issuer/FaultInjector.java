package com.cartati.switching.issuer;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.cartati.switching.fault.FaultModeService;
import com.cartati.switching.fault.FaultModeService.ActiveFault;

/**
 * Mode panne : transforme l'appel à un émetteur selon la panne en vigueur. Placé DANS la chaîne de résilience
 * (sous le TimeLimiter et le CircuitBreaker) : chaque panne simulée est vue par le switch exactement comme la
 * vraie, et c'est le code de production (timeout, circuit, reversal) qui réagit.
 * <ul>
 *   <li>SLOW_BANK : attente de {@code delayMs} puis appel réel ; au-delà de 5 s le TimeLimiter coupe l'attente,
 *       la demande n'est jamais partie (C posera une pierre tombale à réception du reversal) ;</li>
 *   <li>BANK_DOWN : échec « non délivré » sans appel (comme une connexion refusée), compté par le circuit ;</li>
 *   <li>LOST_RESPONSE : appel réel (C décide et provisionne), puis la réponse est jetée : issue ambiguë ;</li>
 *   <li>DUPLICATE_MESSAGE (autorisation seulement) : la même demande part deux fois en parallèle ; la première
 *       réponse est utilisée, la seconde doit être la même décision rejouée par C.</li>
 * </ul>
 */
@Component
public class FaultInjector {

    /** Appel vers l'émetteur concerné par une panne. */
    public enum Operation { AUTHORIZE, VERIFY_OTP, CAPTURE, REVERSE, REFUND }

    private static final Logger log = LoggerFactory.getLogger(FaultInjector.class);

    private final FaultModeService faults;
    private final ExecutorService executor;

    public FaultInjector(FaultModeService faults, @Qualifier("issuerCallExecutor") ExecutorService executor) {
        this.faults = faults;
        this.executor = executor;
    }

    public <T> Callable<T> inject(String issuerId, Operation operation, Callable<T> call) {
        Optional<ActiveFault> active = faults.activeFor(issuerId);
        if (active.isEmpty()) {
            return call;
        }
        ActiveFault fault = active.get();
        return switch (fault.mode()) {
            case SLOW_BANK -> () -> {
                log.warn("Mode panne SLOW_BANK : {} ms avant l'appel à {}", fault.delayMs(), issuerId);
                Thread.sleep(fault.delayMs());
                return call.call();
            };
            case BANK_DOWN -> () -> {
                log.warn("Mode panne BANK_DOWN : {} injoignable", issuerId);
                throw new IssuerCallException(IssuerCallException.Kind.NOT_DELIVERED, 0, null,
                        "Mode panne BANK_DOWN : " + issuerId + " injoignable", null);
            };
            case LOST_RESPONSE -> () -> lostResponse(issuerId, call);
            // Pas sur l'OTP : le doublon consommerait un essai du porteur
            case DUPLICATE_MESSAGE -> operation == Operation.VERIFY_OTP ? call : () -> duplicated(issuerId, call);
            case NONE -> call;
        };
    }

    private static <T> T lostResponse(String issuerId, Callable<T> call) throws Exception {
        String outcome;
        try {
            outcome = String.valueOf(call.call());
        } catch (IssuerCallException e) {
            if (e.kind() == IssuerCallException.Kind.NOT_DELIVERED) {
                throw e; // jamais arrivée chez l'émetteur : rien à perdre
            }
            outcome = e.kind() + " " + e.httpStatus();
        }
        log.warn("Mode panne LOST_RESPONSE : réponse de {} perdue ({})", issuerId, outcome);
        throw new IssuerCallException(IssuerCallException.Kind.AMBIGUOUS, 0, null,
                "Mode panne LOST_RESPONSE : réponse de " + issuerId + " perdue", null);
    }

    private <T> T duplicated(String issuerId, Callable<T> call) throws Exception {
        Future<T> copy = executor.submit(withMdc(call));
        log.warn("Mode panne DUPLICATE_MESSAGE : demande envoyée deux fois à {}", issuerId);
        T first = call.call();
        try {
            T second = copy.get();
            if (first instanceof IssuerAuthorizationResponse a && second instanceof IssuerAuthorizationResponse b) {
                boolean same = a.status() == b.status() && Objects.equals(a.authorizationCode(), b.authorizationCode())
                        && a.refusalCode() == b.refusalCode();
                if (same) {
                    log.info("Mode panne DUPLICATE_MESSAGE : même décision rejouée par {} ({})", issuerId, a.status());
                } else {
                    log.error("Mode panne DUPLICATE_MESSAGE : {} a répondu deux décisions différentes ({} / {})",
                            issuerId, a.status(), b.status());
                }
            } else {
                // Capture, annulation, remboursement : l'émetteur traite le doublon comme un rejeu (sans 2e effet)
                log.info("Mode panne DUPLICATE_MESSAGE : doublon traité par {} ({})", issuerId, second);
            }
        } catch (ExecutionException e) {
            // Le doublon a échoué (ex. 409 si C le voit comme concurrent) : la première réponse reste valable
            log.info("Mode panne DUPLICATE_MESSAGE : le doublon a échoué ({})", e.getCause().getMessage());
        }
        return first;
    }

    private static <T> Callable<T> withMdc(Callable<T> call) {
        Map<String, String> context = MDC.getCopyOfContextMap();
        return () -> {
            if (context != null) {
                MDC.setContextMap(context);
            }
            try {
                return call.call();
            } finally {
                MDC.clear();
            }
        };
    }
}
