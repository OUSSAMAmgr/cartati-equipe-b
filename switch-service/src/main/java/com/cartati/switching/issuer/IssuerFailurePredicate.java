package com.cartati.switching.issuer;

import java.util.function.Predicate;

/**
 * Exceptions comptées comme échecs par le circuit breaker (resilience4j {@code record-failure-predicate}) :
 * tout sauf un refus fonctionnel (4xx) de l'émetteur, qui prouve au contraire qu'il répond.
 */
public class IssuerFailurePredicate implements Predicate<Throwable> {

    @Override
    public boolean test(Throwable throwable) {
        return !(throwable instanceof IssuerCallException e) || e.isIssuerFailure();
    }
}
