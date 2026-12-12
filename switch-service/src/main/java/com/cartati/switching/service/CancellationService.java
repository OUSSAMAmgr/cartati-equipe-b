package com.cartati.switching.service;

import java.time.Clock;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import com.cartati.commons.transaction.IllegalTransitionException;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.issuer.IssuerReply;
import com.cartati.switching.issuer.IssuerReversalRequest;
import com.cartati.switching.issuer.IssuerReversalResponse;
import com.cartati.switching.issuer.ResilientIssuerGateway;

/**
 * Annulation d'une autorisation non capturée, demandée par le commerçant : reversal {@code MERCHANT_CANCEL}
 * envoyé à l'émetteur par la voie HTTP synchrone (le commerçant attend la réponse), qui libère la provision.
 * Déjà ANNULEE : journal rejoué. Autre statut que AUTORISEE : 409. Émetteur muet ou injoignable : 503, rien ne
 * change (le reversal est idempotent chez C, l'annulation peut être redemandée).
 * <p>
 * Sans {@code @Transactional} : aucune transaction ouverte pendant l'appel à l'émetteur.
 */
@Service
public class CancellationService {

    private static final Logger log = LoggerFactory.getLogger(CancellationService.class);

    private final TransactionJournal journal;
    private final ResilientIssuerGateway issuers;
    private final Clock clock;

    public CancellationService(TransactionJournal journal, ResilientIssuerGateway issuers, Clock clock) {
        this.journal = journal;
        this.issuers = issuers;
        this.clock = clock;
    }

    public AuthorizationService.Result cancel(UUID transactionId) {
        SwitchTransaction tx = journal.get(transactionId);
        if (tx.getStatus() == TransactionStatus.ANNULEE) {
            return new AuthorizationService.Result(tx, true);
        }
        if (tx.getStatus() != TransactionStatus.AUTORISEE) {
            throw new IllegalTransitionException(tx.getStatus(), TransactionStatus.ANNULEE);
        }
        IssuerReply<IssuerReversalResponse> reply = issuers.reverse(tx.getIssuerId(),
                IssuerReversalRequest.merchantCancel(transactionId, tx.getAmount(), clock.instant()));
        if (!(reply instanceof IssuerReply.Success<IssuerReversalResponse> success)) {
            throw IssuerReplies.failure(reply, "Annulation");
        }
        if (success.body().status() != TransactionStatus.ANNULEE) {
            // L'émetteur ne retient pas l'annulation (état divergent) : on ne touche pas au journal
            log.error("Annulation : l'émetteur répond {} / {}", success.body().result(), success.body().status());
            throw new IllegalTransitionException(success.body().status(), TransactionStatus.ANNULEE);
        }
        try {
            SwitchTransaction recorded = journal.recordCancellation(transactionId);
            log.info("Annulation commerçant confirmée par {} ({})", recorded.getIssuerId(), success.body().result());
            return new AuthorizationService.Result(recorded, false);
        } catch (IllegalTransitionException | OptimisticLockingFailureException concurrent) {
            SwitchTransaction current = journal.get(transactionId);
            if (current.getStatus() != TransactionStatus.ANNULEE) {
                throw concurrent;
            }
            return new AuthorizationService.Result(current, true);
        }
    }
}
