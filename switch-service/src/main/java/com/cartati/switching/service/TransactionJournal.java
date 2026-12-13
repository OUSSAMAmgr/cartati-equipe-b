package com.cartati.switching.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.IssuerDecision;
import com.cartati.switching.domain.SwitchRefund;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.issuer.IssuerRefundResponse;
import com.cartati.switching.repository.SwitchRefundRepository;
import com.cartati.switching.event.SwitchEvents;
import com.cartati.switching.exception.TransactionNotFoundException;
import com.cartati.switching.repository.SwitchTransactionRepository;

/**
 * Journal des transactions du switch. Chaque méthode est une transaction courte : aucune transaction de base
 * ne reste ouverte pendant l'appel à l'émetteur (jusqu'à 5 s), le pool de connexions n'est jamais bloqué
 * par un émetteur lent. Les modifications concurrentes d'une même entrée sont détectées par {@code @Version}.
 * Chaque changement de statut écrit son événement {@code payment.status} dans l'outbox, dans la même transaction.
 */
@Service
@Transactional(readOnly = true)
public class TransactionJournal {

    private final SwitchTransactionRepository repository;
    private final SwitchRefundRepository refunds;
    private final SwitchEvents events;
    private final Clock clock;

    public TransactionJournal(SwitchTransactionRepository repository, SwitchRefundRepository refunds,
                              SwitchEvents events, Clock clock) {
        this.repository = repository;
        this.refunds = refunds;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Inscrit une nouvelle entrée EN_ATTENTE (validée immédiatement, avant l'appel à l'émetteur). Un doublon
     * de transactionId lève {@code DataIntegrityViolationException} (clé primaire) : géré par AuthorizationIntake.
     */
    @Transactional
    public SwitchTransaction insert(SwitchTransaction transaction) {
        return repository.saveAndFlush(transaction);
    }

    public Optional<SwitchTransaction> find(UUID transactionId) {
        return repository.findById(transactionId);
    }

    public SwitchTransaction get(UUID transactionId) {
        return find(transactionId).orElseThrow(() -> new TransactionNotFoundException(transactionId));
    }

    @Transactional
    public SwitchTransaction recordDecision(UUID transactionId, IssuerDecision decision, long latencyMs) {
        SwitchTransaction tx = get(transactionId);
        tx.applyDecision(decision, latencyMs, clock.instant());
        return published(tx);
    }

    @Transactional
    public SwitchTransaction recordIssuerTimeout(UUID transactionId, long latencyMs) {
        SwitchTransaction tx = get(transactionId);
        tx.markIssuerTimeout(latencyMs, clock.instant());
        published(tx);
        // Même transaction que le timeout : un reversal part forcément, même si le switch s'arrête juste après
        events.reversalRequested(tx);
        return tx;
    }

    @Transactional
    public SwitchTransaction recordIssuerUnavailable(UUID transactionId, long latencyMs) {
        SwitchTransaction tx = get(transactionId);
        tx.refuseWithoutIssuer(RefusalCode.BANQUE_INDISPONIBLE, latencyMs, clock.instant());
        return published(tx);
    }

    /** Capture confirmée par l'émetteur (montant et date qu'il retient) : CAPTUREE + événement, transaction courte. */
    @Transactional
    public SwitchTransaction recordCapture(UUID transactionId, long capturedAmount, Instant issuerCapturedAt) {
        SwitchTransaction tx = get(transactionId);
        tx.capture(capturedAmount, issuerCapturedAt, clock.instant());
        return published(tx);
    }

    /**
     * Remboursement confirmé par l'émetteur : inscrit une fois (clé refundId) et reporté sur l'entrée (cumul,
     * REMBOURSEE au total), avec son événement si l'entrée change. Renvoie le remboursement inscrit.
     */
    @Transactional
    public SwitchRefund recordRefund(IssuerRefundResponse confirmed) {
        Optional<SwitchRefund> known = refunds.findById(confirmed.refundId());
        if (known.isPresent()) {
            return known.get();
        }
        Instant now = clock.instant();
        SwitchTransaction tx = get(confirmed.transactionId());
        if (tx.applyRefund(confirmed.refundedTotal(), confirmed.status(), now)) {
            published(tx);
        }
        return refunds.saveAndFlush(SwitchRefund.create(confirmed.refundId(), confirmed.transactionId(),
                confirmed.amount(), confirmed.refundedTotal(), confirmed.status(), confirmed.refundedAt(), now));
    }

    public Optional<SwitchRefund> findRefund(UUID refundId) {
        return refunds.findById(refundId);
    }

    /** Annulation par le commerçant confirmée par l'émetteur : ANNULEE + événement. */
    @Transactional
    public SwitchTransaction recordCancellation(UUID transactionId) {
        SwitchTransaction tx = get(transactionId);
        tx.cancel(clock.instant());
        return published(tx);
    }

    /**
     * Accusé du reversal par l'émetteur. Entrée encore EN_ATTENTE : elle prend l'état final de l'émetteur
     * (ANNULEE ou REFUSEE) et l'acquéreur en est informé. Transaction inconnue du journal : ignorée.
     */
    @Transactional
    public Optional<SwitchTransaction> acknowledgeReversal(UUID transactionId, TransactionStatus issuerStatus,
                                                          RefusalCode issuerRefusal) {
        Optional<SwitchTransaction> found = repository.findById(transactionId);
        found.ifPresent(tx -> {
            if (tx.acknowledgeReversal(issuerStatus, issuerRefusal, clock.instant())) {
                published(tx);
            }
        });
        return found;
    }

    /** Republie les reversals restés sans accusé depuis {@code retryAfter}. @return nombre de relances */
    @Transactional
    public int retryUnacknowledgedReversals(Duration retryAfter, int limit) {
        Instant now = clock.instant();
        List<UUID> ids = repository.lockReversalsAwaitingAcknowledgement(now.minus(retryAfter), limit);
        for (UUID id : ids) {
            SwitchTransaction tx = get(id);
            tx.retryReversal(now);
            repository.flush();
            events.reversalRequested(tx);
        }
        return ids.size();
    }

    /**
     * Flush d'abord : un conflit de version (requête concurrente) échoue ici, avant d'écrire l'événement ; puis
     * l'événement, dans la même transaction que le changement du journal.
     */
    private SwitchTransaction published(SwitchTransaction tx) {
        repository.flush();
        events.statusChanged(tx);
        return tx;
    }
}
