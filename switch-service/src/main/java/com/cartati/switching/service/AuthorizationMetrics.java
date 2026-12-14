package com.cartati.switching.service;

import org.springframework.stereotype.Component;

import com.cartati.switching.domain.SwitchTransaction;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Issues des autorisations vues par le switch (L16, dashboard Grafana) :
 * {@code cartati_switch_authorizations_total{issuer, channel, step, status, refusal_code, pending_reason}}.
 * <ul>
 *   <li>{@code step} : {@code REQUEST} (demande de l'acquéreur) ou {@code OTP} (décision après le code) ;</li>
 *   <li>un rejeu (doublon idempotent) n'est pas compté : une transaction = une issue par étape ;</li>
 *   <li>les refus sans appel à l'émetteur (anti-fraude, token-service, banque indisponible) sont comptés aussi.</li>
 * </ul>
 * Aucune donnée de carte en étiquette (cardinalité bornée : émetteurs × canaux × statuts × codes).
 */
@Component
public class AuthorizationMetrics {

    static final String NAME = "cartati.switch.authorizations";
    private static final String NONE = "NONE";

    public enum Step { REQUEST, OTP }

    private final MeterRegistry meters;

    public AuthorizationMetrics(MeterRegistry meters) {
        this.meters = meters;
    }

    public void record(Step step, SwitchTransaction tx) {
        Counter.builder(NAME)
                .description("Issues des demandes d'autorisation traitées par le switch")
                .tag("issuer", tx.getIssuerId() == null ? NONE : tx.getIssuerId())
                .tag("channel", tx.getChannel() == null ? NONE : tx.getChannel().name())
                .tag("step", step.name())
                .tag("status", tx.getStatus().name())
                .tag("refusal_code", tx.getRefusalCode() == null ? NONE : tx.getRefusalCode().name())
                .tag("pending_reason", tx.getPendingReason() == null ? NONE : tx.getPendingReason().name())
                .register(meters)
                .increment();
    }
}
