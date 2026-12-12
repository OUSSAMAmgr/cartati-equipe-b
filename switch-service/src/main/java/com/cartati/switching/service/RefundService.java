package com.cartati.switching.service;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import com.cartati.commons.transaction.IllegalTransitionException;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.SwitchRefund;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.dto.RefundRequest;
import com.cartati.switching.dto.RefundResponse;
import com.cartati.switching.exception.IdempotencyConflictException;
import com.cartati.switching.exception.IssuerRejectedException;
import com.cartati.switching.issuer.IssuerRefundRequest;
import com.cartati.switching.issuer.IssuerRefundResponse;
import com.cartati.switching.issuer.IssuerReply;
import com.cartati.switching.issuer.ResilientIssuerGateway;

/**
 * Remboursement relayé à l'émetteur, qui fait foi (somme ≤ capturé contrôlée sous son verrou ; idempotent sur le
 * refundId). Le switch exige une entrée capturée, relaie la demande, puis inscrit la confirmation (cumul et
 * statut de l'émetteur). Un refundId déjà confirmé est rejoué depuis le journal sans rappeler l'émetteur.
 * <p>
 * Sans {@code @Transactional} : aucune transaction ouverte pendant l'appel à l'émetteur.
 */
@Service
public class RefundService {

    static final String EXCESSIVE_REFUND = "REMBOURSEMENT_EXCESSIF";
    private static final int RECORD_ATTEMPTS = 3;
    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    private final TransactionJournal journal;
    private final ResilientIssuerGateway issuers;

    public RefundService(TransactionJournal journal, ResilientIssuerGateway issuers) {
        this.journal = journal;
        this.issuers = issuers;
    }

    /** @param replayed vrai si ce refundId avait déjà été confirmé */
    public record Result(RefundResponse response, boolean replayed) {
    }

    public Result refund(RefundRequest request) {
        Optional<SwitchRefund> known = journal.findRefund(request.refundId());
        if (known.isPresent()) {
            return replay(known.get(), request);
        }
        SwitchTransaction tx = journal.get(request.transactionId());
        if (!tx.isCaptured()) {
            throw new IllegalTransitionException(tx.getStatus(), TransactionStatus.REMBOURSEE);
        }
        if (request.amount() > tx.getCapturedAmount()) {
            throw new IssuerRejectedException(422, EXCESSIVE_REFUND);
        }
        IssuerReply<IssuerRefundResponse> reply = issuers.refund(tx.getIssuerId(),
                new IssuerRefundRequest(request.refundId(), request.transactionId(), request.amount()));
        if (!(reply instanceof IssuerReply.Success<IssuerRefundResponse> success)) {
            throw IssuerReplies.failure(reply, "Remboursement");
        }
        SwitchRefund recorded = record(success.body());
        log.info("Remboursement de {} centimes confirmé par {} ({} / {} capturés, {})", recorded.getAmount(),
                tx.getIssuerId(), recorded.getRefundedTotal(), tx.getCapturedAmount(), recorded.getStatusAfter());
        return new Result(RefundResponse.of(recorded), false);
    }

    /** Deux remboursements simultanés modifient la même entrée (@Version) : on réessaie sur l'état à jour. */
    private SwitchRefund record(IssuerRefundResponse confirmed) {
        for (int attempt = 1; ; attempt++) {
            try {
                return journal.recordRefund(confirmed);
            } catch (OptimisticLockingFailureException | DataIntegrityViolationException concurrent) {
                Optional<SwitchRefund> done = journal.findRefund(confirmed.refundId());
                if (done.isPresent()) {
                    return done.get();
                }
                if (attempt == RECORD_ATTEMPTS) {
                    throw concurrent;
                }
            }
        }
    }

    private static Result replay(SwitchRefund refund, RefundRequest request) {
        if (!refund.getTransactionId().equals(request.transactionId()) || refund.getAmount() != request.amount()) {
            throw new IdempotencyConflictException();
        }
        log.info("Remboursement déjà confirmé : journal rejoué");
        return new Result(RefundResponse.of(refund), true);
    }
}
