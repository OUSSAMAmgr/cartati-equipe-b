package com.cartati.switching.service;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.commons.transaction.RefusalCode;
import com.cartati.switching.domain.IssuerDecision;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.exception.TransactionNotFoundException;
import com.cartati.switching.repository.SwitchTransactionRepository;

/**
 * Journal des transactions du switch. Chaque méthode est une transaction courte : aucune transaction de base
 * ne reste ouverte pendant l'appel à l'émetteur (jusqu'à 5 s), le pool de connexions n'est jamais bloqué
 * par un émetteur lent. Les modifications concurrentes d'une même entrée sont détectées par {@code @Version}.
 */
@Service
@Transactional(readOnly = true)
public class TransactionJournal {

    private final SwitchTransactionRepository repository;
    private final Clock clock;

    public TransactionJournal(SwitchTransactionRepository repository, Clock clock) {
        this.repository = repository;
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
        return tx;
    }

    @Transactional
    public SwitchTransaction recordIssuerTimeout(UUID transactionId, long latencyMs) {
        SwitchTransaction tx = get(transactionId);
        tx.markIssuerTimeout(latencyMs, clock.instant());
        return tx;
    }

    @Transactional
    public SwitchTransaction recordIssuerUnavailable(UUID transactionId, Long latencyMs) {
        SwitchTransaction tx = get(transactionId);
        tx.refuseWithoutIssuer(RefusalCode.BANQUE_INDISPONIBLE, latencyMs, clock.instant());
        return tx;
    }
}
