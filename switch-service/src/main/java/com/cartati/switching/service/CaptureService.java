package com.cartati.switching.service;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import com.cartati.commons.transaction.IllegalTransitionException;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.exception.AmountAboveAuthorizedException;
import com.cartati.switching.exception.IdempotencyConflictException;
import com.cartati.switching.issuer.IssuerCaptureRequest;
import com.cartati.switching.issuer.IssuerCaptureResponse;
import com.cartati.switching.issuer.IssuerReply;
import com.cartati.switching.issuer.ResilientIssuerGateway;

/**
 * Capture relayée à l'émetteur, idempotente sur le transactionId. Déjà capturée du même montant : réponse du
 * journal rejouée sans rappeler l'émetteur (autre montant : 409). Sinon AUTORISEE exigée et montant ≤ autorisé,
 * puis appel résilient ; seule la confirmation de l'émetteur fait passer le journal à CAPTUREE.
 * <p>
 * Sans {@code @Transactional} : aucune transaction ouverte pendant l'appel à l'émetteur (voir AuthorizationService).
 */
@Service
public class CaptureService {

    private static final Logger log = LoggerFactory.getLogger(CaptureService.class);

    private final TransactionJournal journal;
    private final ResilientIssuerGateway issuers;

    public CaptureService(TransactionJournal journal, ResilientIssuerGateway issuers) {
        this.journal = journal;
        this.issuers = issuers;
    }

    public AuthorizationService.Result capture(UUID transactionId, long amount) {
        SwitchTransaction tx = journal.get(transactionId);
        if (tx.isCaptured()) {
            return replayed(tx, amount);
        }
        if (tx.getStatus() != TransactionStatus.AUTORISEE) {
            throw new IllegalTransitionException(tx.getStatus(), TransactionStatus.CAPTUREE);
        }
        if (amount > tx.getAmount()) {
            throw new AmountAboveAuthorizedException(amount, tx.getAmount());
        }
        IssuerReply<IssuerCaptureResponse> reply =
                issuers.capture(tx.getIssuerId(), new IssuerCaptureRequest(transactionId, amount));
        if (!(reply instanceof IssuerReply.Success<IssuerCaptureResponse> success)) {
            throw IssuerReplies.failure(reply, "Capture");
        }
        long captured = success.body().capturedAmount();
        try {
            SwitchTransaction recorded = journal.recordCapture(transactionId, captured,
                    success.body().capturedAt());
            log.info("Capture de {} centimes confirmée par {} ({})", captured, recorded.getIssuerId(),
                    recorded.getMaskedPan());
            return new AuthorizationService.Result(recorded, false);
        } catch (IllegalTransitionException | OptimisticLockingFailureException concurrent) {
            // Même capture reçue en parallèle et déjà enregistrée : on renvoie le journal
            return replayed(journal.get(transactionId), amount);
        }
    }

    private static AuthorizationService.Result replayed(SwitchTransaction tx, long amount) {
        if (!tx.isCaptured()) {
            throw new IllegalTransitionException(tx.getStatus(), TransactionStatus.CAPTUREE);
        }
        if (tx.getCapturedAmount() != amount) {
            throw new IdempotencyConflictException();
        }
        log.info("Capture déjà enregistrée : journal rejoué");
        return new AuthorizationService.Result(tx, true);
    }
}
